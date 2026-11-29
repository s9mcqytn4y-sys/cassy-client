"use client";

import { useEffect, useId, useRef, useState } from "react";
import { CircleCheck, WifiOff, X } from "lucide-react";
import { useLocale } from "./Providers";

/**
 * Top-layer non-intrusive toast & offline alert region following modern-web-guidance:
 * - Uses `popover="manual"` when supported so toasts float in the Top Layer without light-dismiss,
 *   with a feature-detected fixed fallback for older browsers (zero external dependencies).
 * - Exposes a keyboard-focusable Close button and pauses auto-dismiss while focused.
 * - Keeps an always-mounted polite ARIA live region fallback for screen readers without `ariaNotify`.
 */
export function Notices({
  toast,
  offline,
  offlineText,
  onDismissToast,
  onToastFocusChange
}: {
  toast: string | null;
  offline: boolean;
  offlineText: string;
  onDismissToast?: () => void;
  onToastFocusChange?: (focused: boolean) => void;
}) {
  const { t } = useLocale();
  const popoverId = useId();
  const popoverRef = useRef<HTMLDivElement>(null);
  const [supportsPopover, setSupportsPopover] = useState(false);

  useEffect(() => {
    setSupportsPopover(typeof HTMLElement !== "undefined" && "showPopover" in HTMLElement.prototype);
  }, []);

  useEffect(() => {
    const el = popoverRef.current as (HTMLDivElement & { showPopover?: () => void; hidePopover?: () => void }) | null;
    if (!el || !supportsPopover) return;
    try {
      if (toast) {
        if (!el.matches(":popover-open")) el.showPopover?.();
      } else if (el.matches(":popover-open")) {
        el.hidePopover?.();
      }
    } catch {
      // Guard against transient DOM state transitions.
    }
  }, [toast, supportsPopover]);

  useEffect(() => {
    if (!toast) return;
    const doc = document as Document & { ariaNotify?: (msg: string) => void };
    if (typeof doc.ariaNotify === "function") {
      doc.ariaNotify(toast);
    }
  }, [toast]);

  return (
    <div
      role="region"
      aria-label={t.notificationsRegion}
      className="pointer-events-none fixed inset-x-0 top-[max(0.75rem,env(safe-area-inset-top))] z-30 flex flex-col items-center gap-2 px-4"
    >
      <div role="alert" className="w-full max-w-md">
        {offline ? (
          <p className="pointer-events-auto flex items-center gap-2.5 rounded-2xl border border-[var(--state-warn-fg)]/20 bg-[var(--state-warn-bg)] px-4 py-3 text-sm font-semibold text-[var(--state-warn-fg)] shadow-md">
            <WifiOff size={18} aria-hidden="true" className="shrink-0" />
            <span>{offlineText}</span>
          </p>
        ) : null}
      </div>

      {/* Polite live region stays mounted in DOM; visible <p> uses 150ms spring enter animation (PRD N10). */}
      <div
        id={popoverId}
        ref={popoverRef}
        role="status"
        aria-live="polite"
        {...(supportsPopover ? ({ popover: "manual" } as Record<string, string>) : {})}
        onFocus={() => onToastFocusChange?.(true)}
        onBlur={(e) => {
          if (!e.currentTarget.contains(e.relatedTarget as Node | null)) {
            onToastFocusChange?.(false);
          }
        }}
        className={
          supportsPopover
            ? "cassy-toast-popover pointer-events-auto fixed inset-x-4 top-[max(4.5rem,calc(env(safe-area-inset-top)+3.75rem))] bottom-auto mx-auto w-auto max-w-md rounded-2xl border border-white/15 bg-brand/95 p-0 text-brand-fg shadow-lg backdrop-blur-md"
            : toast
              ? "pointer-events-auto mt-14 w-full max-w-md rounded-2xl bg-brand/95 p-0 text-brand-fg shadow-lg backdrop-blur-md"
              : "w-full max-w-md"
        }
      >
        {toast ? (
          <div className="flex items-center justify-between gap-2 py-1.5 pl-4 pr-1.5">
            <p className="flex min-w-0 items-center gap-2.5 py-1.5 text-sm font-semibold motion-safe:animate-enter">
              <CircleCheck size={18} aria-hidden="true" className="shrink-0" />
              <span className="break-words">{toast}</span>
            </p>
            {onDismissToast ? (
              <button
                type="button"
                {...(supportsPopover ? ({ popovertarget: popoverId, popovertargetaction: "hide" } as Record<string, string>) : {})}
                aria-label={t.close}
                onClick={onDismissToast}
                className="grid h-11 w-11 shrink-0 cursor-pointer place-items-center rounded-xl text-brand-fg/90 transition hover:bg-white/15"
              >
                <X size={16} aria-hidden="true" />
              </button>
            ) : null}
          </div>
        ) : null}
      </div>
    </div>
  );
}
