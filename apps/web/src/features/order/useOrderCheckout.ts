"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, apiFetch } from "@/lib/api";
import type { Messages } from "@/lib/messages";
import { normalizeSubmissionText } from "@/lib/sanitize";
import { buildByItemSplits, toOrderItems, type CartAction, type CartLine } from "./cart";
import { checkoutMessageKey, type ActiveOrder } from "./status";
import type { BankCode, PaymentInfo, PayMethod, Quote, SplitMode, SplitShareLink } from "./types";

interface CreatedOrderItem {
  id: string;
  quantity: number;
  parent_order_item_id?: string | null;
}

function cacheTrackingToken(idempotencyKey: string, orderId: string, token: string) {
  try {
    window.sessionStorage.setItem(`cassy.trackKey:${idempotencyKey}`, token);
    window.sessionStorage.setItem(`cassy.trackOrder:${orderId}`, token);
  } catch {
    // Ignore sessionStorage restrictions.
  }
}

function readCachedTrackingToken(idempotencyKey: string, orderId: string): string | null {
  try {
    return (
      window.sessionStorage.getItem(`cassy.trackKey:${idempotencyKey}`) ??
      window.sessionStorage.getItem(`cassy.trackOrder:${orderId}`) ??
      null
    );
  } catch {
    return null;
  }
}

interface PendingSplitPayload {
  strategy: "equal" | "by_item";
  split_count?: number;
  splits?: { label: string; items: { order_item_id: string; quantity: number }[] }[];
}

interface UseOrderCheckoutParams {
  resume: ActiveOrder | null | undefined;
  lines: CartLine[];
  attemptKey: React.MutableRefObject<string | null>;
  quote: Quote | null;
  methods: PayMethod[];
  guestName: string;
  splitMode: SplitMode;
  splitCount: number | null;
  unitAssignments: Record<string, number>;
  t: Messages;
  dispatch: React.Dispatch<CartAction>;
  setCartOpen: (open: boolean) => void;
  setSplitMode: (mode: SplitMode) => void;
  setSplitCount: (count: number | null) => void;
  onSessionExpired: () => void;
  onQuoteStale: () => void;
}

/** Manages guest checkout submission, idempotent payment initiation, and equal/by_item split share creation. */
export function useOrderCheckout({
  resume,
  lines,
  attemptKey,
  quote,
  methods,
  guestName,
  splitMode,
  splitCount,
  unitAssignments,
  t,
  dispatch,
  setCartOpen,
  setSplitMode,
  setSplitCount,
  onSessionExpired,
  onQuoteStale
}: UseOrderCheckoutParams) {
  const [placing, setPlacing] = useState(false);
  const [checkoutError, setCheckoutError] = useState<string | null>(null);
  const [order, setOrder] = useState<ActiveOrder["order"] | null>(null);
  const [payment, setPayment] = useState<PaymentInfo | null>(null);
  const [viewingPayment, setViewingPayment] = useState(false);
  const [shares, setShares] = useState<SplitShareLink[] | null>(null);
  const [picked, setPicked] = useState<PayMethod | null>(null);
  const [bank, setBank] = useState<BankCode>("bca");

  const method = picked && methods.includes(picked) ? picked : methods[0];
  const pendingSplit = useRef<PendingSplitPayload | null>(null);
  const resumed = useRef(false);

  const initiatePayment = useCallback(
    async (orderId: string, key: string, via: PayMethod, viaBank: BankCode = bank) => {
      const { payment: created } = await apiFetch<{ payment: PaymentInfo }>(
        `/api/v1/public/guest/orders/${encodeURIComponent(orderId)}/payments`,
        {
          method: "POST",
          body: {
            idempotency_key: via === "bank_transfer" ? `${key}_${via}_${viaBank}` : `${key}_${via}`,
            method: via,
            ...(via === "bank_transfer" ? { bank: viaBank } : {})
          }
        }
      );
      setPayment({
        ...created,
        method: created.method ?? via,
        bank: created.bank ?? (via === "bank_transfer" ? viaBank : undefined)
      });
      setViewingPayment(true);
    },
    [bank]
  );

  useEffect(() => {
    if (resumed.current || !resume) return;
    resumed.current = true;
    const { order: saved, payment: savedPayment, shares: savedShares } = resume;
    setOrder(saved);
    if (savedShares?.length) {
      setShares(savedShares);
      setViewingPayment(true);
    } else if (savedPayment) {
      setPayment(savedPayment);
      setViewingPayment(true);
    } else {
      initiatePayment(saved.id, saved.payKey, method).catch(() => setCheckoutError(t.checkoutFailed));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [resume]);

  const checkout = useCallback(async () => {
    if (!quote) return;
    if (typeof navigator !== "undefined" && !navigator.onLine) {
      setCheckoutError(t.offlineCheckoutBlocked);
      return;
    }
    setPlacing(true);
    setCheckoutError(null);
    const key = (attemptKey.current ??= crypto.randomUUID());
    const cartSnapshot = lines;
    try {
      const created = await apiFetch<{
        order: { id: string; order_number?: string; items?: CreatedOrderItem[] };
        tracking_token?: string;
      }>("/api/v1/public/guest/orders", {
        method: "POST",
        body: {
          idempotency_key: key,
          customer_name: normalizeSubmissionText(guestName, 60) || t.guestDefault,
          expected_quote_fingerprint: quote.quote_fingerprint,
          items: toOrderItems(cartSnapshot)
        }
      });
      const payKey = `pay_${key}`;
      if (created.tracking_token) {
        cacheTrackingToken(key, created.order.id, created.tracking_token);
      }
      const resolvedTracking =
        created.tracking_token ?? readCachedTrackingToken(key, created.order.id) ?? order?.tracking ?? null;
      setOrder({ id: created.order.id, number: created.order.order_number, tracking: resolvedTracking, payKey });

      const people = Math.max(2, splitCount ?? 2);
      const createdItems = created.order.items ?? [];
      let splitBody: PendingSplitPayload | null = null;
      if (splitMode === "by_item" && createdItems.length >= cartSnapshot.length) {
        const splits = buildByItemSplits(cartSnapshot, createdItems, people, unitAssignments, t.splitPersonLabel);
        if (splits.length >= 2) {
          splitBody = { strategy: "by_item", splits };
        }
      }
      if (!splitBody && splitMode !== "full" && splitCount !== null) {
        splitBody = { strategy: "equal", split_count: people };
      }
      pendingSplit.current = splitBody;
      dispatch({ type: "clear" });
      setCartOpen(false);

      if (splitBody) {
        const { links } = await apiFetch<{ links: SplitShareLink[] }>(
          `/api/v1/public/guest/orders/${encodeURIComponent(created.order.id)}/splits`,
          { method: "POST", body: splitBody }
        );
        pendingSplit.current = null;
        setShares(
          links.map(({ split_number, label, amount, token: shareToken }) => ({
            split_number,
            label,
            amount,
            token: shareToken
          }))
        );
        setViewingPayment(true);
      } else {
        await initiatePayment(created.order.id, payKey, method);
      }
    } catch (err) {
      const code = err instanceof ApiError ? (err.details as { code?: unknown } | undefined)?.code : undefined;
      setCheckoutError(t[checkoutMessageKey(code)]);
      if (code === "GUEST_SESSION_EXPIRED") onSessionExpired();
      else if (code === "QUOTE_CHANGED" || code === "UNAVAILABLE") onQuoteStale();
    } finally {
      setPlacing(false);
    }
  }, [
    attemptKey,
    dispatch,
    guestName,
    initiatePayment,
    lines,
    method,
    onQuoteStale,
    onSessionExpired,
    quote,
    setCartOpen,
    splitCount,
    splitMode,
    t,
    unitAssignments
  ]);

  const newAttempt = useCallback(
    async (via: PayMethod, viaBank: BankCode = bank) => {
      if (!order) return;
      setPicked(via);
      setPlacing(true);
      setCheckoutError(null);
      try {
        await initiatePayment(order.id, `pay_${crypto.randomUUID()}`, via, viaBank);
      } catch (err) {
        const code = err instanceof ApiError ? (err.details as { code?: unknown } | undefined)?.code : undefined;
        setCheckoutError(t[checkoutMessageKey(code)]);
      } finally {
        setPlacing(false);
      }
    },
    [bank, initiatePayment, order, t]
  );

  const resumePayment = useCallback(async () => {
    if (!order) return;
    setCheckoutError(null);
    if (payment || shares) {
      setViewingPayment(true);
      return;
    }
    setPlacing(true);
    try {
      if (pendingSplit.current !== null) {
        const { links } = await apiFetch<{ links: SplitShareLink[] }>(
          `/api/v1/public/guest/orders/${encodeURIComponent(order.id)}/splits`,
          { method: "POST", body: pendingSplit.current }
        );
        pendingSplit.current = null;
        setShares(
          links.map(({ split_number, label, amount, token: shareToken }) => ({
            split_number,
            label,
            amount,
            token: shareToken
          }))
        );
        setViewingPayment(true);
      } else {
        await initiatePayment(order.id, order.payKey, method);
      }
    } catch {
      setCheckoutError(t.checkoutFailed);
    } finally {
      setPlacing(false);
    }
  }, [initiatePayment, method, order, payment, shares, t]);

  const startOver = useCallback(() => {
    dispatch({ type: "clear" });
    setOrder(null);
    setPayment(null);
    setShares(null);
    setSplitMode("full");
    setSplitCount(null);
    setViewingPayment(false);
    setCheckoutError(null);
  }, [dispatch, setSplitCount, setSplitMode]);

  return {
    placing,
    checkoutError,
    order,
    payment,
    viewingPayment,
    setViewingPayment,
    shares,
    method,
    setPicked,
    bank,
    setBank,
    checkout,
    newAttempt,
    resumePayment,
    startOver
  };
}
