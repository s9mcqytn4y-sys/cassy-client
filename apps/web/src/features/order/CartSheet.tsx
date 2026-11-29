"use client";

import React, { useMemo } from "react";
import { Minus, Plus, UtensilsCrossed } from "lucide-react";
import { useLocale } from "@/components/Providers";
import { Sheet } from "@/components/Sheet";
import { StateIllustration } from "@/components/StateIllustration";
import { formatIdr } from "@/lib/format";
import { isValidGuestName, stripControlChars } from "@/lib/sanitize";
import { optionNames, splitUnitKey, type CartAction, type CartLine } from "./cart";
import { pickSmartPairings } from "./menu";
import { defaultVariant } from "./MenuItems";
import { BankPicker, METHOD_LABEL, PaymentMethodPicker } from "./PaymentMethodPicker";
import type { BankCode, CatalogProduct, PayMethod, Quote, SplitMode } from "./types";

export { METHOD_LABEL };

function Row({ label, value, strong }: { label: string; value: number; strong?: boolean }) {
  return (
    <div className={`flex justify-between ${strong ? "mt-2 border-t border-subtle pt-3 text-lg font-extrabold" : "py-1 text-sm text-subink"}`}>
      <span>{label}</span>
      <span className="whitespace-nowrap tabular-nums">{formatIdr(value)}</span>
    </div>
  );
}

function Thumbnail48({ src }: { src?: string | null }) {
  if (!src) {
    return (
      <span aria-hidden="true" className="grid h-12 w-12 shrink-0 place-items-center rounded-xl bg-muted text-subink">
        <UtensilsCrossed size={18} strokeWidth={1.6} />
      </span>
    );
  }
  return (
    <img
      src={src}
      alt=""
      width={48}
      height={48}
      loading="lazy"
      aria-hidden="true"
      className="h-12 w-12 shrink-0 rounded-xl bg-muted object-cover"
    />
  );
}

export { splitUnitKey };

export function CartSheet({
  lines,
  multiVariant,
  dispatch,
  quote,
  quoteLoading,
  quoteFailed,
  onRetryQuote,
  guestName,
  onGuestName,
  placing,
  error,
  canOrder,
  methods,
  method,
  onMethod,
  bank,
  onBank,
  splitEqualEnabled,
  splitByItemEnabled = false,
  splitMode = "full",
  onSplitMode,
  splitCount,
  onSplitCount,
  unitAssignments = {},
  onAssignUnit,
  catalogProducts = [],
  onQuickAddPairing,
  onPay,
  onClose
}: {
  lines: CartLine[];
  multiVariant: Set<string>;
  dispatch: (action: CartAction) => void;
  quote: Quote | null;
  quoteLoading: boolean;
  quoteFailed: boolean;
  onRetryQuote: () => void;
  guestName: string;
  onGuestName: (value: string) => void;
  placing: boolean;
  error: string | null;
  canOrder: boolean;
  methods: PayMethod[];
  method: PayMethod;
  onMethod: (method: PayMethod) => void;
  bank: BankCode;
  onBank: (bank: BankCode) => void;
  splitEqualEnabled: boolean;
  splitByItemEnabled?: boolean;
  splitMode?: SplitMode;
  onSplitMode?: (mode: SplitMode) => void;
  splitCount: number | null;
  onSplitCount: (count: number | null) => void;
  unitAssignments?: Record<string, number>;
  onAssignUnit?: (unitKey: string, personIndex: number) => void;
  catalogProducts?: CatalogProduct[];
  onQuickAddPairing?: (product: CatalogProduct) => void;
  onPay: () => void;
  onClose: () => void;
}) {
  const { t } = useLocale();
  const invalidName = !isValidGuestName(guestName);
  const pairings = canOrder && onQuickAddPairing ? pickSmartPairings(catalogProducts, lines, 2) : [];
  const productMap = useMemo(() => new Map(catalogProducts.map((p) => [p.id, p])), [catalogProducts]);
  const totalUnits = useMemo(() => lines.reduce((sum, l) => sum + l.quantity, 0), [lines]);
  const canByItem = splitByItemEnabled && totalUnits >= 2;
  const anySplitOption = splitEqualEnabled || canByItem;
  const peopleCount = Math.max(2, Math.min(splitMode === "by_item" ? 6 : 20, splitCount ?? 2));

  const assignedPeople = useMemo(() => {
    if (splitMode !== "by_item") return new Set<number>();
    const used = new Set<number>();
    let globalIdx = 0;
    for (const line of lines) {
      for (let u = 0; u < line.quantity; u++) {
        const key = splitUnitKey(line.key, u);
        const raw = unitAssignments[key];
        const person = raw !== undefined && raw >= 0 && raw < peopleCount ? raw : globalIdx % peopleCount;
        used.add(person);
        globalIdx++;
      }
    }
    return used;
  }, [splitMode, lines, unitAssignments, peopleCount]);

  const byItemIncomplete = splitMode === "by_item" && assignedPeople.size < 2;

  const modes: { id: SplitMode; label: string }[] = [
    { id: "full", label: t.splitModeFull },
    ...(splitEqualEnabled ? [{ id: "equal" as const, label: t.splitModeEqual }] : []),
    ...(canByItem ? [{ id: "by_item" as const, label: t.splitModeByItem }] : [])
  ];

  let runningUnitIdx = 0;

  return (
    <Sheet title={t.cart} onClose={onClose}>
      {lines.length === 0 ? (
        <div className="flex flex-col items-center py-8 text-center">
          <StateIllustration kind="empty" width={140} height={105} className="mb-3" />
          <p className="text-sm font-medium text-subink">{t.cartEmpty}</p>
        </div>
      ) : null}

      <ul className="divide-y divide-[var(--border-subtle)]">
        {lines.map((line, index) => {
          const priced = quote?.lines[index];
          const variant = multiVariant.has(line.productId) ? priced?.variant_name : undefined;
          const details = line.details ?? [variant, ...optionNames(priced?.selected_options)].filter(Boolean);
          const label = [line.name, ...details].join(", ");
          const imageUrl = productMap.get(line.productId)?.image_url;
          const baseUnitIdx = runningUnitIdx;
          runningUnitIdx += line.quantity;

          return (
            <li key={line.key} className="py-4">
              <div className="flex items-start gap-3">
                <Thumbnail48 src={imageUrl} />
                <div className="min-w-0 flex-1">
                  <p className="text-[0.9375rem] font-semibold leading-snug text-ink">{line.name}</p>
                  {details.length > 0 ? <p className="mt-0.5 text-sm text-subink">{details.join(", ")}</p> : null}
                  {line.notes ? <p className="mt-0.5 text-sm italic text-subink">{line.notes}</p> : null}
                  {priced ? <p className="mt-1.5 whitespace-nowrap text-base font-bold tabular-nums">{formatIdr(priced.subtotal_amount)}</p> : null}
                </div>
                <div role="group" aria-label={label} className="flex shrink-0 items-center gap-1 rounded-full bg-muted p-1">
                  <button
                    type="button"
                    aria-label={`${t.decrease} ${label}`}
                    onClick={() => dispatch({ type: "setQuantity", key: line.key, quantity: line.quantity - 1 })}
                    className="btn-secondary h-11 w-11 rounded-full"
                  >
                    <Minus size={18} aria-hidden="true" />
                  </button>
                  <span className="min-w-7 text-center font-bold tabular-nums">{line.quantity}</span>
                  <button
                    type="button"
                    aria-label={`${t.increase} ${label}`}
                    onClick={() => dispatch({ type: "setQuantity", key: line.key, quantity: line.quantity + 1 })}
                    className="btn-secondary h-11 w-11 rounded-full"
                  >
                    <Plus size={18} aria-hidden="true" />
                  </button>
                </div>
              </div>

              {splitMode === "by_item" && onAssignUnit ? (
                <div className="mt-2.5 space-y-1.5 pl-[3.75rem]">
                  {Array.from({ length: line.quantity }).map((_, u) => {
                    const uKey = splitUnitKey(line.key, u);
                    const raw = unitAssignments[uKey];
                    const selectedPerson =
                      raw !== undefined && raw >= 0 && raw < peopleCount ? raw : (baseUnitIdx + u) % peopleCount;
                    return (
                      <div key={uKey} className="flex flex-wrap items-center gap-1.5">
                        {line.quantity > 1 ? (
                          <span className="mr-1 text-xs font-semibold tabular-nums text-subink">#{u + 1}</span>
                        ) : null}
                        {Array.from({ length: peopleCount }).map((__, pIdx) => {
                          const pLabel = t.splitPersonLabel.replace("{n}", String(pIdx + 1));
                          const active = selectedPerson === pIdx;
                          return (
                            <button
                              key={pIdx}
                              type="button"
                              aria-pressed={active}
                              onClick={() => onAssignUnit(uKey, pIdx)}
                              className={`min-h-[36px] cursor-pointer rounded-full border px-3 text-xs font-bold transition ${
                                active
                                  ? "border-brand bg-brand text-brand-fg"
                                  : "border-subtle bg-canvas text-ink hover:border-brand"
                              }`}
                            >
                              {pLabel}
                            </button>
                          );
                        })}
                      </div>
                    );
                  })}
                </div>
              ) : null}
            </li>
          );
        })}
      </ul>

      {lines.length > 0 ? (
        <>
          {pairings.length > 0 ? (
            <section aria-label={t.pairingTitle} className="mt-4">
              <h3 className="text-sm font-bold text-ink">{t.pairingTitle}</h3>
              <ul className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-2">
                {pairings.map((item) => {
                  const variant = defaultVariant(item);
                  return (
                    <li
                      key={item.id}
                      className="flex items-center justify-between gap-2.5 rounded-xl border border-subtle bg-canvas px-3 py-2.5"
                    >
                      <Thumbnail48 src={item.image_url} />
                      <div className="min-w-0 flex-1">
                        <p className="line-clamp-2 text-sm font-semibold leading-snug text-ink">{item.name}</p>
                        {variant ? (
                          <p className="mt-0.5 whitespace-nowrap text-xs font-medium tabular-nums text-subink">{formatIdr(variant.price)}</p>
                        ) : null}
                      </div>
                      <button
                        type="button"
                        onClick={() => onQuickAddPairing?.(item)}
                        aria-label={`${t.pairingAdd} ${item.name}`}
                        className="btn-secondary inline-flex min-h-[44px] shrink-0 cursor-pointer items-center gap-1 rounded-full px-3 text-xs font-bold"
                      >
                        <Plus size={14} aria-hidden="true" />
                        <span>{t.pairingAdd}</span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            </section>
          ) : null}

          <h3 className="mt-5 text-base font-bold">{t.orderSummary}</h3>
          <div aria-live="polite" className="mt-2 rounded-2xl bg-muted px-4 py-3">
            {quote ? (
              <>
                <Row label={t.subtotal} value={quote.subtotal_amount} />
                {quote.discount_amount > 0 ? <Row label={t.discount} value={-quote.discount_amount} /> : null}
                {quote.service_charge_amount > 0 ? <Row label={t.service} value={quote.service_charge_amount} /> : null}
                {quote.tax_amount > 0 ? <Row label={t.tax} value={quote.tax_amount} /> : null}
                <Row label={t.total} value={quote.total_amount} strong />
              </>
            ) : quoteFailed ? (
              <div role="alert" className="text-sm">
                <p>{t.quoteFailed}</p>
                <button type="button" onClick={onRetryQuote} className="btn-secondary mt-2 min-h-[44px] px-4 font-semibold">
                  {t.retry}
                </button>
              </div>
            ) : (
              <p className="text-sm text-subink">{t.calculating}</p>
            )}
          </div>

          <label htmlFor="guest-name" className="mt-5 block text-base font-bold">
            {t.guestName}
          </label>
          <input
            id="guest-name"
            value={guestName}
            onChange={(e) => onGuestName(stripControlChars(e.target.value, 60))}
            maxLength={60}
            autoComplete="given-name"
            aria-invalid={invalidName ? "true" : "false"}
            aria-describedby={invalidName ? "guest-name-hint guest-name-error" : "guest-name-hint"}
            className="input-field mt-1 w-full"
          />
          <p id="guest-name-hint" className="mt-1 text-xs text-subink">
            {t.guestNameHint}{" "}
            <a href="/legal" target="_blank" rel="noopener" className="underline">{t.legal}</a>
          </p>
          {invalidName ? (
            <p id="guest-name-error" role="alert" className="mt-1 text-xs font-semibold text-[var(--state-err-fg)]">
              {t.invalidGuestName}
            </p>
          ) : null}

          {anySplitOption && modes.length > 1 ? (
            <fieldset className="mt-5">
              <legend className="text-base font-bold">{t.splitModeLabel}</legend>
              <div
                role="radiogroup"
                aria-label={t.splitModeLabel}
                className={`mt-2 grid gap-1.5 rounded-2xl bg-muted p-1.5 ${modes.length === 3 ? "grid-cols-3" : "grid-cols-2"}`}
              >
                {modes.map((m) => {
                  const active = splitMode === m.id;
                  return (
                    <button
                      key={m.id}
                      type="button"
                      role="radio"
                      aria-checked={active}
                      onClick={() => {
                        onSplitMode?.(m.id);
                        onSplitCount(m.id === "full" ? null : Math.max(2, splitCount ?? 2));
                      }}
                      className={`min-h-[44px] cursor-pointer rounded-xl px-2 text-xs font-bold transition ${
                        active
                          ? "bg-brand text-brand-fg shadow-sm"
                          : "bg-transparent text-ink hover:bg-surface/70"
                      }`}
                    >
                      {m.label}
                    </button>
                  );
                })}
              </div>

              {splitMode !== "full" ? (
                <div className="mt-3 rounded-2xl border border-subtle bg-canvas px-4 py-3">
                  <div className="flex items-center justify-between gap-3">
                    <span className="text-sm font-semibold">{t.splitPeople}</span>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        aria-label={`${t.decrease} ${t.splitPeople}`}
                        disabled={peopleCount <= 2}
                        onClick={() => onSplitCount(peopleCount - 1)}
                        className="btn-secondary h-11 w-11 rounded-full"
                      >
                        <Minus size={18} aria-hidden="true" />
                      </button>
                      <span aria-live="polite" className="min-w-7 text-center font-bold tabular-nums">{peopleCount}</span>
                      <button
                        type="button"
                        aria-label={`${t.increase} ${t.splitPeople}`}
                        disabled={peopleCount >= (splitMode === "by_item" ? Math.min(6, totalUnits) : 20)}
                        onClick={() => onSplitCount(peopleCount + 1)}
                        className="btn-secondary h-11 w-11 rounded-full"
                      >
                        <Plus size={18} aria-hidden="true" />
                      </button>
                    </div>
                  </div>
                  <p className="mt-2 text-xs text-subink">
                    {splitMode === "by_item" ? t.splitByItemHint : t.splitHint}
                  </p>
                  {byItemIncomplete ? (
                    <p role="alert" className="mt-1.5 text-xs font-semibold text-[var(--state-err-fg)]">
                      {t.splitByItemIncomplete}
                    </p>
                  ) : null}
                </div>
              ) : null}
            </fieldset>
          ) : null}

          {methods.length > 1 && splitMode === "full" ? (
            <fieldset className="mt-5">
              <legend className="text-base font-bold">{t.payMethod}</legend>
              <PaymentMethodPicker methods={methods} selected={method} onSelect={onMethod} />
              {method === "bank_transfer" ? (
                <BankPicker selected={bank} disabled={placing} label={t.selectBank} onSelect={onBank} />
              ) : null}
            </fieldset>
          ) : null}

          {error ? (
            <p role="alert" className="mt-3 text-sm font-semibold text-[var(--state-err-fg)]">
              {error}
            </p>
          ) : null}

          <div className="sticky bottom-0 -mx-5 mt-6 border-t border-subtle bg-surface px-5 pb-[max(0.875rem,env(safe-area-inset-bottom))] pt-3.5">
            {!canOrder ? (
              <p role="status" className="mb-2 text-center text-xs font-semibold text-subink">
                {t.closedTitle}
              </p>
            ) : null}
            <button
              type="button"
              disabled={!canOrder || !quote || quoteLoading || placing || invalidName || byItemIncomplete}
              onClick={onPay}
              className="btn-primary min-h-[56px] w-full cursor-pointer rounded-xl text-base font-bold disabled:cursor-not-allowed"
            >
              {!canOrder
                ? t.closedTitle
                : placing
                  ? t.placing
                  : !quote
                    ? t.calculating
                    : splitMode !== "full"
                      ? `${t.splitPay} ${formatIdr(quote.total_amount)}`
                      : `${t.pay} ${formatIdr(quote.total_amount)}`}
            </button>
          </div>
        </>
      ) : null}
    </Sheet>
  );
}
