"use client";

import { useEffect, useState } from "react";
import { Check, CircleCheck, ExternalLink, QrCode, Share2 } from "lucide-react";
import { useLocale } from "@/components/Providers";
import { QrCodeSvg } from "@/components/QrCodeSvg";
import { Sheet } from "@/components/Sheet";
import { apiFetch } from "@/lib/api";
import { formatIdr } from "@/lib/format";
import type { SplitShareLink } from "./types";

const POLL_MS = 5_000;

/** Hands out the share links of a split order and shows which shares are paid (W13). */
export function SplitView({
  orderId,
  orderNumber,
  storeName,
  shares,
  canSelfCancel = false,
  cancelling = false,
  onCancelOrder,
  onNotify,
  onBack
}: {
  orderId: string;
  orderNumber?: string;
  storeName?: string;
  shares: SplitShareLink[];
  canSelfCancel?: boolean;
  cancelling?: boolean;
  onCancelOrder?: (reason?: string) => void;
  onNotify?: (message: string) => void;
  onBack: () => void;
}) {
  const { t } = useLocale();
  const [paid, setPaid] = useState<Set<number>>(new Set());
  const [qrFor, setQrFor] = useState<number | null>(null);
  const [copied, setCopied] = useState<number | null>(null);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelReason, setCancelReason] = useState<string>("");

  useEffect(() => {
    let stop = false;
    const load = async () => {
      if (document.hidden) return;
      try {
        const { splits } = await apiFetch<{ splits: { split_number: number; status: string }[] }>(
          `/api/v1/public/guest/orders/${encodeURIComponent(orderId)}/splits`
        );
        if (!stop) setPaid(new Set(splits.filter((s) => s.status === "paid").map((s) => s.split_number)));
      } catch {
        // The next poll tries again; the order tracker still reports the final result.
      }
    };
    void load();
    const id = setInterval(load, POLL_MS);
    return () => {
      stop = true;
      clearInterval(id);
    };
  }, [orderId]);

  useEffect(() => {
    if (copied === null) return;
    const timer = setTimeout(() => setCopied(null), 2500);
    return () => clearTimeout(timer);
  }, [copied]);

  const urlOf = (s: SplitShareLink) => `${window.location.origin}/bagian/${encodeURIComponent(s.token)}`;
  const send = async (s: SplitShareLink) => {
    const url = urlOf(s);
    const title = s.label || `${t.share} ${s.split_number}`;
    try {
      if (navigator.share) {
        await navigator.share({ title, url });
        return;
      }
      await navigator.clipboard.writeText(url);
      setCopied(s.split_number);
    } catch {
      // A dismissed share sheet is not an error.
    }
  };

  const reasons = [t.cancelReasonChangeMenu, t.cancelReasonChangePayment, t.cancelReasonCancelVisit];

  return (
    <section className="mx-auto max-w-md py-8 pl-[max(1.25rem,env(safe-area-inset-left))] pr-[max(1.25rem,env(safe-area-inset-right))] pt-[max(2rem,env(safe-area-inset-top))]">
      <h1 className="text-2xl font-bold">{t.splitTitle}</h1>
      <p className="mt-2 text-sm text-subink">{t.splitIntro}</p>
      <ul className="mt-6 space-y-3">
        {shares.map((s) => {
          const done = paid.has(s.split_number);
          const shareTitle = s.label || `${t.share} ${s.split_number}`;
          return (
            <li key={s.split_number} className="rounded-2xl border border-subtle bg-surface p-4 shadow-xs">
              <div className="flex items-baseline justify-between gap-3">
                <span className="font-bold text-ink">{shareTitle}</span>
                <span className="whitespace-nowrap font-bold tabular-nums text-ink">{formatIdr(s.amount)}</span>
              </div>
              <p className={`mt-1 inline-flex items-center gap-1.5 text-sm font-semibold ${done ? "text-[var(--state-ok-fg)]" : "text-subink"}`}>
                {done ? <CircleCheck size={16} aria-hidden="true" /> : null}
                <span>{done ? t.sharePaid : t.shareWaiting}</span>
              </p>
              {!done ? (
                <div className="mt-3 flex flex-wrap gap-2">
                  <a href={urlOf(s)} className="btn-primary inline-flex min-h-[48px] items-center gap-1.5 px-4 text-sm font-semibold">
                    <ExternalLink size={16} aria-hidden="true" />
                    <span>{t.shareOpen}</span>
                  </a>
                  <button type="button" onClick={() => void send(s)} className="btn-secondary inline-flex min-h-[48px] items-center gap-1.5 px-4 text-sm font-semibold">
                    {copied === s.split_number ? <Check size={16} aria-hidden="true" /> : <Share2 size={16} aria-hidden="true" />}
                    <span>{t.shareSend}</span>
                  </button>
                  <button
                    type="button"
                    aria-expanded={qrFor === s.split_number}
                    onClick={() => setQrFor(qrFor === s.split_number ? null : s.split_number)}
                    className="btn-secondary inline-flex min-h-[48px] items-center gap-1.5 px-4 text-sm font-semibold"
                  >
                    <QrCode size={16} aria-hidden="true" />
                    <span>{qrFor === s.split_number ? t.shareHideQr : t.shareShowQr}</span>
                  </button>
                </div>
              ) : null}
              {copied === s.split_number ? <p role="status" className="mt-2 text-sm">{t.shareCopied}</p> : null}
              {qrFor === s.split_number && !done ? (
                <div data-testid="split-qr-code" className="mt-3 rounded-xl border border-subtle bg-white p-3 text-center">
                  <QrCodeSvg
                    value={urlOf(s)}
                    size={200}
                    downloadMeta={{
                      storeName,
                      orderLabel: `${orderNumber ?? orderId} - ${shareTitle}`,
                      amountLabel: formatIdr(s.amount),
                      filename: `cassy-split-${orderNumber ?? orderId}-${s.split_number}`,
                      pngLabel: t.downloadQrPng,
                      onDownloaded: () => onNotify?.(t.qrDownloaded)
                    }}
                  />
                </div>
              ) : null}
            </li>
          );
        })}
      </ul>
      <div className="mt-8 flex flex-wrap items-center gap-3">
        <button type="button" onClick={onBack} className="btn-secondary min-h-[48px] px-5 font-semibold">
          {t.back}
        </button>
        {canSelfCancel && paid.size === 0 && onCancelOrder ? (
          <button
            type="button"
            disabled={cancelling}
            onClick={() => setCancelOpen(true)}
            className="min-h-[48px] cursor-pointer rounded-xl border border-[var(--state-err-fg)]/30 bg-surface px-4 text-sm font-semibold text-[var(--state-err-fg)] transition hover:bg-[var(--state-err-bg)] disabled:opacity-50"
          >
            {cancelling ? t.cancellingOrder : t.cancelOrder}
          </button>
        ) : null}
      </div>

      {cancelOpen && onCancelOrder ? (
        <Sheet title={t.cancelConfirmTitle} onClose={() => setCancelOpen(false)}>
          <p className="text-sm leading-relaxed text-subink">{t.cancelConfirmBody}</p>
          <p className="mt-4 text-xs font-bold uppercase tracking-wide text-subink">{t.cancelReasonLabel}</p>
          <div className="mt-2 flex flex-wrap gap-2">
            {reasons.map((r) => {
              const selected = cancelReason === r;
              return (
                <button
                  key={r}
                  type="button"
                  aria-pressed={selected}
                  onClick={() => setCancelReason(selected ? "" : r)}
                  className={`min-h-[48px] cursor-pointer rounded-full border px-4 text-xs font-semibold transition ${
                    selected ? "border-brand bg-brand text-brand-fg" : "border-subtle bg-canvas text-ink"
                  }`}
                >
                  {r}
                </button>
              );
            })}
          </div>
          <div className="mt-6 flex flex-col gap-2.5 sm:flex-row">
            <button type="button" onClick={() => setCancelOpen(false)} className="btn-secondary min-h-[48px] flex-1 rounded-xl font-semibold">
              {t.cancelKeepOrder}
            </button>
            <button
              type="button"
              disabled={cancelling}
              onClick={() => {
                setCancelOpen(false);
                onCancelOrder(cancelReason || undefined);
              }}
              className="min-h-[48px] flex-1 cursor-pointer rounded-xl bg-[var(--state-err-fg)] px-4 font-bold text-white transition hover:opacity-90 disabled:opacity-50"
            >
              {cancelling ? t.cancellingOrder : t.cancelConfirmCta}
            </button>
          </div>
        </Sheet>
      ) : null}
    </section>
  );
}
