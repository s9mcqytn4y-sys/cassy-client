"use client";

import React, { useEffect, useRef, useState } from "react";
import { Bell, BellOff, CircleCheck, Clock, MailCheck } from "lucide-react";
import { useLocale } from "@/components/Providers";
import { StateIllustration } from "@/components/StateIllustration";
import { apiFetch } from "@/lib/api";
import type { Messages } from "@/lib/messages";
import { isValidEmail, normalizeSubmissionText, stripControlChars, suggestEmailCorrection } from "@/lib/sanitize";
import { progressStep } from "./status";
import type { ServiceMode } from "./types";

const MAX_EMAIL_SENDS = 3;
const EMAIL_COOLDOWN_SEC = 60;

export { suggestEmailCorrection };

function stepCopy(t: Messages, mode: ServiceMode) {
  return mode === "table"
    ? { status: [t.statusReceived, t.statusPreparing, t.statusOnTheWay, t.statusDelivered], line: 4 }
    : { status: [t.statusReceived, t.statusPreparing, t.statusReady, t.statusServed], line: 4 };
}

function ProgressSteps({ status, mode }: { status?: string; mode: ServiceMode }) {
  const { t, locale } = useLocale();
  const step = progressStep(status);
  const copy = stepCopy(t, mode);
  const labels = copy.status;
  const [reachedAt, setReachedAt] = useState<Record<number, string>>({});
  const firstStep = useRef(step);
  useEffect(() => {
    if (step === firstStep.current) return;
    const now = new Date().toLocaleTimeString(locale, { hour: "2-digit", minute: "2-digit" });
    setReachedAt((prev) => (prev[step] ? prev : { ...prev, [step]: now }));
  }, [step, locale]);
  return (
    <>
      <p aria-live="polite" className="mt-4 text-sm text-subink">
        {t.statusLabel}: <strong className="font-bold text-ink">{labels[step]}</strong>
      </p>
      <ol aria-label={t.progressLabel} className="mt-3 grid grid-cols-4 gap-2">
        {labels.slice(0, copy.line).map((label, i) => {
          const active = i <= step;
          const current = i === step;
          return (
            <li
              key={label}
              aria-current={current ? "step" : undefined}
              className="flex min-w-0 flex-col"
            >
              <span
                aria-hidden="true"
                className={`h-1.5 w-full rounded-full motion-safe:transition-colors motion-safe:duration-150 ${
                  active ? "bg-brand" : "bg-muted"
                }`}
              />
              <span className={`mt-2 text-[11px] leading-snug sm:text-xs ${current ? "font-extrabold text-ink" : active ? "font-semibold text-ink" : "font-medium text-subink"}`}>
                {label}
              </span>
              {reachedAt[i] ? (
                <span className="mt-0.5 text-[11px] tabular-nums text-subink">{reachedAt[i]}</span>
              ) : null}
            </li>
          );
        })}
      </ol>
    </>
  );
}

export function PaymentCancelledOrRefundedSection({
  phase,
  moneyTaken,
  orderNumber,
  onOrderAgain
}: {
  phase: "cancelled" | "refunded";
  moneyTaken: boolean;
  orderNumber?: string;
  onOrderAgain: () => void;
}) {
  const { t } = useLocale();
  const title = phase === "refunded" ? t.refundedTitle : t.cancelledTitle;
  const body = phase === "refunded" ? t.refundedBody : moneyTaken ? t.cancelledPaidBody : t.cancelledBody;
  return (
    <section className="mx-auto max-w-md px-5 py-8 md:max-w-lg">
      <div className="rounded-3xl border border-subtle bg-surface p-6 text-center shadow-sm md:p-8">
        <StateIllustration
          kind={phase === "refunded" ? "refund" : "sessionExpired"}
          width={152}
          height={114}
          className="mx-auto mb-4"
        />
        <h1 className="text-2xl font-bold text-ink">{title}</h1>
        {orderNumber ? (
          <p className="mt-5 text-sm text-subink">
            {t.orderNumber}
            <span className="mt-0.5 block font-mono text-3xl font-extrabold tabular-nums text-ink">{orderNumber}</span>
          </p>
        ) : null}
        <p role="status" className="mt-4 text-base text-ink">{body}</p>
        {phase === "refunded" || moneyTaken ? (
          <p className="mt-3 rounded-xl bg-canvas px-4 py-2.5 text-xs leading-relaxed text-subink">
            {t.refundSlaNote}
          </p>
        ) : null}
        <button type="button" onClick={onOrderAgain} className="btn-primary mt-8 min-h-[56px] w-full rounded-xl text-base font-bold">
          {t.orderAgain}
        </button>
      </div>
    </section>
  );
}

export function PaymentPaidSection({
  orderId,
  orderNumber,
  status,
  estimatedPrepMinutes,
  serviceMode,
  muted,
  bellEnabled = true,
  emailReceiptEnabled = true,
  onToggleSound,
  onOrderAgain
}: {
  orderId: string;
  orderNumber?: string;
  status?: string;
  estimatedPrepMinutes?: number;
  serviceMode: ServiceMode;
  muted: boolean;
  bellEnabled?: boolean;
  emailReceiptEnabled?: boolean;
  onToggleSound: () => void;
  onOrderAgain: () => void;
}) {
  const { t } = useLocale();
  const [email, setEmail] = useState("");
  const [touched, setTouched] = useState(false);
  const [emailError, setEmailError] = useState<string | null>(null);
  const [receipt, setReceipt] = useState<"idle" | "sending" | "sent" | "failed">("idle");
  const [sentTo, setSentTo] = useState<string | null>(null);
  const [sendCount, setSendCount] = useState(0);
  const [cooldownSec, setCooldownSec] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (cooldownSec <= 0) return;
    const id = setInterval(() => {
      setCooldownSec((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);
    return () => clearInterval(id);
  }, [cooldownSec]);

  const suggestion = suggestEmailCorrection(email);
  const cleanCurrent = normalizeSubmissionText(email, 254);
  const showInvalid = Boolean(emailError) || (touched && cleanCurrent.length > 0 && (!isValidEmail(cleanCurrent) || Boolean(suggestion)));
  const activeErrorText = emailError ?? (showInvalid ? t.invalidEmail : null);
  const limitReached = sendCount >= MAX_EMAIL_SENDS;

  const sendReceipt = async (e: React.FormEvent) => {
    e.preventDefault();
    if (cooldownSec > 0 || limitReached) return;
    setTouched(true);
    const cleanEmail = normalizeSubmissionText(email, 254);
    if (!isValidEmail(cleanEmail) || suggestEmailCorrection(cleanEmail)) {
      setEmailError(t.invalidEmail);
      inputRef.current?.focus();
      return;
    }
    setEmailError(null);
    setReceipt("sending");
    try {
      await apiFetch(`/api/v1/public/guest/orders/${encodeURIComponent(orderId)}/receipt/send`, {
        method: "POST",
        body: { channel: "email", to: cleanEmail }
      });
      setReceipt("sent");
      setSentTo(cleanEmail);
      setSendCount((c) => c + 1);
      setCooldownSec(EMAIL_COOLDOWN_SEC);
    } catch {
      setReceipt("failed");
    }
  };

  return (
    <section className="mx-auto max-w-md px-5 py-8 md:max-w-lg">
      <div className="rounded-3xl border border-subtle bg-surface p-6 shadow-sm md:p-8">
        <div className="flex items-center gap-3">
          <span className="inline-flex shrink-0 text-[var(--state-ok-fg)] motion-safe:animate-pop">
            <CircleCheck size={44} aria-hidden="true" />
          </span>
          <div>
            <h1 className="text-2xl font-extrabold tracking-tight text-ink">{t.paidTitle}</h1>
            {orderNumber ? (
              <p className="mt-0.5 text-xs font-semibold uppercase tracking-wider text-subink">
                {t.orderNumber}
              </p>
            ) : null}
          </div>
        </div>
        {orderNumber ? (
          <p className="mt-3 font-mono text-4xl font-extrabold tabular-nums tracking-tight text-ink">{orderNumber}</p>
        ) : null}

        <ProgressSteps status={status} mode={serviceMode} />

        {(estimatedPrepMinutes && estimatedPrepMinutes > 0) || bellEnabled ? (
          <div className="mt-4 flex flex-wrap items-center justify-between gap-2.5 rounded-2xl bg-canvas px-3.5 py-2.5">
            {estimatedPrepMinutes && estimatedPrepMinutes > 0 ? (
              <span className="inline-flex items-center gap-1.5 text-xs font-semibold tabular-nums text-ink">
                <Clock size={15} aria-hidden="true" className="text-subink" />
                <span>{t.estimatedPrepMinutes.replace("{minutes}", String(estimatedPrepMinutes))}</span>
              </span>
            ) : <span />}
            {bellEnabled ? (
              <button
                type="button"
                onClick={onToggleSound}
                className="btn-secondary inline-flex min-h-[48px] cursor-pointer items-center gap-1.5 rounded-xl px-3.5 text-xs font-bold"
              >
                {muted ? <BellOff size={15} aria-hidden="true" /> : <Bell size={15} aria-hidden="true" />}
                <span>{muted ? t.unmuteSound : t.muteSound}</span>
              </button>
            ) : null}
          </div>
        ) : null}

        {emailReceiptEnabled ? (
          <form onSubmit={sendReceipt} noValidate className="mt-6 border-t border-subtle pt-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label htmlFor="receipt-email" className="block text-sm font-bold text-ink">
                {t.receiptEmail}
              </label>
              {sentTo ? (
                <span role="status" className="inline-flex items-center gap-1 rounded-full bg-[var(--state-ok-bg)] px-2.5 py-0.5 text-xs font-bold text-[var(--state-ok-fg)]">
                  <MailCheck size={13} aria-hidden="true" />
                  <span>{t.emailSentBadge.replace("{email}", sentTo)}</span>
                </span>
              ) : null}
            </div>
            <div className="mt-1.5 flex gap-2">
              <input
                ref={inputRef}
                id="receipt-email"
                type="email"
                required
                value={email}
                onBlur={() => setTouched(true)}
                onChange={(e) => {
                  setEmail(stripControlChars(e.target.value, 254));
                  if (emailError) setEmailError(null);
                }}
                autoComplete="email"
                aria-invalid={showInvalid ? "true" : "false"}
                aria-describedby={activeErrorText ? "receipt-email-hint receipt-email-error" : "receipt-email-hint"}
                className={`input-field min-w-0 flex-1 ${showInvalid ? "user-invalid-fallback" : ""}`}
              />
              <button
                type="submit"
                disabled={receipt === "sending" || cooldownSec > 0 || limitReached}
                className="btn-secondary min-h-[48px] shrink-0 rounded-xl px-4 text-sm font-semibold tabular-nums"
              >
                {receipt === "sending"
                  ? t.sending
                  : cooldownSec > 0
                    ? t.emailResendCooldown.replace("{seconds}", String(cooldownSec))
                    : sentTo
                      ? t.emailResendReady
                      : t.send}
              </button>
            </div>

            {suggestion ? (
              <div className="mt-2 flex flex-wrap items-center gap-2 rounded-xl bg-[var(--state-warn-bg)] px-3 py-2 text-xs font-semibold text-[var(--state-warn-fg)]">
                <span>{t.emailDidYouMean} <strong>{suggestion}</strong>?</span>
                <button
                  type="button"
                  onClick={() => {
                    setEmail(suggestion);
                    setEmailError(null);
                  }}
                  className="min-h-[48px] cursor-pointer rounded-lg border border-[var(--state-warn-fg)]/30 bg-surface px-3.5 py-1 text-xs font-bold text-ink"
                >
                  {t.emailUseSuggestion}
                </button>
              </div>
            ) : null}

            <p id="receipt-email-hint" className="mt-1.5 text-xs text-subink">
              {t.receiptEmailHint}{" "}
              <a href="/legal" target="_blank" rel="noopener" className="underline">{t.legal}</a>
            </p>
            {activeErrorText ? (
              <p id="receipt-email-error" role="alert" className="mt-1.5 text-xs font-semibold text-[var(--state-err-fg)]">
                {activeErrorText}
              </p>
            ) : null}
            {limitReached ? (
              <p role="status" className="mt-1.5 text-xs font-semibold text-subink">
                {t.emailSendLimitReached}
              </p>
            ) : null}
            {receipt === "failed" ? (
              <p role="alert" className="mt-2 text-sm font-semibold text-[var(--state-err-fg)]">{t.receiptFailed}</p>
            ) : null}
          </form>
        ) : null}

        <button type="button" onClick={onOrderAgain} className="btn-primary mt-6 min-h-[56px] w-full rounded-xl text-base font-bold">
          {t.orderAgain}
        </button>
      </div>
    </section>
  );
}
