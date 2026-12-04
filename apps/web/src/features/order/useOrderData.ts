"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, apiFetch, isMaintenance } from "@/lib/api";
import { toOrderItems, type CartLine } from "./cart";
import { isFinal, readActiveOrder, reconnectDelay, writeActiveOrder, type ActiveOrder } from "./status";
import type { CatalogCategory, CatalogProduct, GuestOrderSummary, Quote, StoreCms, TableInfo } from "./types";

export type LoadState = "loading" | "ready" | "missing" | "maintenance" | "failed";

export interface OrderData {
  table: TableInfo;
  cms: StoreCms;
  categories: CatalogCategory[];
  products: CatalogProduct[];
  resume: ActiveOrder | null;
  orders: GuestOrderSummary[];
}

/** Loads table info, public menu catalog, CMS metadata, and active guest session/order state for a QR token. */
export function useOrderData(token: string) {
  const [state, setState] = useState<LoadState>("loading");
  const [data, setData] = useState<OrderData | null>(null);

  const load = useCallback(async () => {
    setState("loading");
    try {
      const path = encodeURIComponent(token);
      const table = await apiFetch<TableInfo>(`/api/v1/public/qr/${path}`);
      const slug = encodeURIComponent(table.store_slug);
      let resume = readActiveOrder(token);
      const shouldStartSession = table.ordering_open && !resume;
      const [catalog, cmsResponse, owned] = await Promise.all([
        apiFetch<{ categories?: CatalogCategory[]; products?: CatalogProduct[] }>(`/api/v1/public/stores/${slug}/catalog`),
        apiFetch<{ cms?: StoreCms }>(`/api/v1/public/stores/${slug}/cms`).catch(() => ({ cms: {} })),
        resume
          ? apiFetch<{ orders?: GuestOrderSummary[] }>("/api/v1/public/guest/orders").catch(() => null)
          : Promise.resolve(null),
        shouldStartSession
          ? apiFetch(`/api/v1/public/qr/${path}/session`, { method: "POST", body: {} })
          : Promise.resolve(null)
      ]);
      let orders = owned?.orders ?? [];
      // A new session would orphan the saved order, so keep the cookie while this device still owns it.
      if (resume && !orders.some((o) => o.id === resume?.order.id)) {
        writeActiveOrder(token, null);
        resume = null;
        orders = [];
        if (table.ordering_open) {
          await apiFetch(`/api/v1/public/qr/${path}/session`, { method: "POST", body: {} });
        }
      }
      setData({
        table,
        cms: cmsResponse.cms ?? {},
        categories: catalog.categories ?? [],
        products: catalog.products ?? [],
        resume,
        orders
      });
      setState("ready");
    } catch (err) {
      setState(err instanceof ApiError && err.status === 404 ? "missing" : isMaintenance(err) ? "maintenance" : "failed");
    }
  }, [token]);

  useEffect(() => {
    void load();
  }, [load]);

  return { state, data, reload: load };
}

/** Debounces server-authoritative order quote requests whenever the store slug or cart lines change. */
export function useQuote(slug: string | undefined, lines: CartLine[]) {
  const [quote, setQuote] = useState<Quote | null>(null);
  const [failed, setFailed] = useState(false);
  const [loading, setLoading] = useState(false);
  const requestId = useRef(0);
  const abortRef = useRef<AbortController | null>(null);

  const refresh = useCallback(async () => {
    abortRef.current?.abort();
    const id = ++requestId.current;
    if (!slug || lines.length === 0) {
      abortRef.current = null;
      setQuote(null);
      setFailed(false);
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    try {
      const result = await apiFetch<Quote>(`/api/v1/public/stores/${encodeURIComponent(slug)}/orders/quote`, {
        method: "POST",
        body: { order_type: "dine_in", items: toOrderItems(lines) },
        signal: controller.signal
      });
      if (id !== requestId.current || controller.signal.aborted) return;
      setQuote(result);
      setFailed(false);
    } catch (err) {
      if (id !== requestId.current || (err instanceof DOMException && err.name === "AbortError")) return;
      setQuote(null);
      setFailed(true);
    } finally {
      if (id === requestId.current) setLoading(false);
    }
  }, [slug, lines]);

  useEffect(() => {
    const timer = setTimeout(() => void refresh(), 250);
    return () => {
      clearTimeout(timer);
      abortRef.current?.abort();
    };
  }, [refresh]);

  return { quote, failed, loading, refresh };
}

interface Tracked {
  status?: string;
  payment_status?: string;
  order_number?: string;
  expires_at?: string;
  estimated_prep_minutes?: number;
}

const POLL_MS = 10_000;

/**
 * Follows an order over the guest socket and falls back to slow polling, which the rate limit can bear.
 * Both stop once the order is final; a dropped socket reconnects with backoff.
 */
export function useOrderProgress(trackingToken: string | null) {
  const [tracked, setTracked] = useState<Tracked | null>(null);
  const pollRef = useRef<(() => Promise<void>) | null>(null);

  useEffect(() => {
    if (!trackingToken) {
      setTracked(null);
      pollRef.current = null;
      return;
    }
    let stopped = false;
    let socket: WebSocket | null = null;
    let retry: ReturnType<typeof setTimeout> | undefined;
    let attempt = 0;
    let timer: ReturnType<typeof setInterval> | undefined;
    // Coming back from an e-wallet app (or a hidden tab) checks at once instead of waiting for the next poll.
    const onVisible = () => {
      if (!document.hidden) void poll();
    };
    const stop = () => {
      stopped = true;
      pollRef.current = null;
      clearInterval(timer);
      clearTimeout(retry);
      socket?.close();
      document.removeEventListener("visibilitychange", onVisible);
      window.removeEventListener("pageshow", onVisible);
      window.removeEventListener("online", onVisible);
    };
    const poll = async () => {
      try {
        const result = await apiFetch<Tracked>(`/api/v1/public/orders/track/${encodeURIComponent(trackingToken)}`);
        if (stopped) return;
        setTracked(result);
        if (isFinal(result)) stop();
      } catch {
        // The next poll or socket event retries.
      }
    };
    pollRef.current = poll;
    let lastSeq = 0;
    const reconnectLater = () => {
      if (!stopped) retry = setTimeout(() => void connect(), reconnectDelay(attempt++));
    };
    const connect = async () => {
      try {
        const { ticket } = await apiFetch<{ ticket: string }>("/api/v1/public/guest/ws-ticket", { method: "POST", body: {} });
        if (stopped) return;
        const scheme = window.location.protocol === "https:" ? "wss:" : "ws:";
        const seqParam = lastSeq > 0 ? `&last_seq=${lastSeq}` : "";
        socket = new WebSocket(`${scheme}//${window.location.host}/ws?ticket=${encodeURIComponent(ticket)}${seqParam}`);
        socket.onopen = () => {
          attempt = 0;
        };
        socket.onmessage = (ev) => {
          try {
            const frame = JSON.parse(String(ev.data)) as { seq?: unknown };
            if (typeof frame?.seq === "number" && frame.seq > lastSeq) {
              lastSeq = frame.seq;
            }
          } catch {
            // Non-JSON frame.
          }
          void poll();
        };
        socket.onclose = reconnectLater;
      } catch (err) {
        if (err instanceof ApiError && (err.status === 401 || err.status === 403)) {
          return;
        }
        reconnectLater();
      }
    };
    timer = setInterval(() => void poll(), POLL_MS);
    document.addEventListener("visibilitychange", onVisible);
    window.addEventListener("pageshow", onVisible);
    window.addEventListener("online", onVisible);
    void poll();
    void connect();
    return stop;
  }, [trackingToken]);

  const refresh = useCallback(() => {
    void pollRef.current?.();
  }, []);

  return { tracked, refresh };
}
