"use client";

import React, { useEffect, useId, useRef } from "react";
import { X } from "lucide-react";
import { useLocale } from "./Providers";

/** Bottom sheet on a native dialog: focus trap and Escape come from the browser, and Back/backdrop closes it. */
export function Sheet({ title, onClose, children }: { title: string; onClose: () => void; children: React.ReactNode }) {
  const { t } = useLocale();
  const titleId = useId();
  const ref = useRef<HTMLDialogElement>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    let mounted = true;
    dialog.showModal();
    if (window.history.state?.cassySheet !== titleId) {
      window.history.pushState({ ...window.history.state, cassySheet: titleId }, "");
    }
    const onPop = () => onCloseRef.current();
    const onDialogClose = () => {
      if (mounted && !dialog.open) onCloseRef.current();
    };
    window.addEventListener("popstate", onPop);
    dialog.addEventListener("close", onDialogClose);

    // Fallback light-dismiss for browsers without HTMLDialogElement closedby (e.g. Safari iOS).
    let removeFallback: (() => void) | undefined;
    if (!("closedBy" in HTMLDialogElement.prototype)) {
      const onClick = (e: MouseEvent) => {
        if (e.target !== dialog) return;
        const r = dialog.getBoundingClientRect();
        const inContent = e.clientY >= r.top && e.clientY <= r.bottom && e.clientX >= r.left && e.clientX <= r.right;
        if (!inContent) dialog.close();
      };
      dialog.addEventListener("click", onClick);
      removeFallback = () => dialog.removeEventListener("click", onClick);
    }

    return () => {
      mounted = false;
      removeFallback?.();
      window.removeEventListener("popstate", onPop);
      dialog.removeEventListener("close", onDialogClose);
      if (dialog.open) dialog.close();
      // React can reopen this dialog before an effect cleanup has settled.
      queueMicrotask(() => {
        if (!dialog.open && window.history.state?.cassySheet === titleId) window.history.back();
      });
    };
  }, [titleId]);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      {...({ closedby: "any" } as Record<string, string>)}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="cassy-sheet fixed inset-x-0 top-auto bottom-0 m-0 max-h-[90dvh] w-full max-w-full overflow-y-auto rounded-t-3xl bg-surface p-0 text-ink shadow-xl md:inset-0 md:m-auto md:h-fit md:max-h-[85dvh] md:max-w-xl md:rounded-2xl"
    >
      <div className="sticky top-0 z-10 border-b border-subtle/60 bg-surface px-5 pb-3 pt-2.5 md:pt-4">
        <span aria-hidden="true" className="mx-auto mb-2 block h-1 w-10 rounded-full bg-[var(--border-strong)] opacity-40 md:hidden" />
        <div className="flex items-center justify-between gap-3">
          <h2 id={titleId} className="text-xl font-extrabold leading-tight tracking-tight">{title}</h2>
          <button
            type="button"
            aria-label={t.close}
            onClick={onClose}
            className="grid h-12 w-12 shrink-0 cursor-pointer place-items-center rounded-full bg-muted motion-safe:transition-transform motion-safe:active:scale-[0.95]"
          >
            <X size={20} aria-hidden="true" />
          </button>
        </div>
      </div>
      <div className="px-5 pb-[max(1.5rem,env(safe-area-inset-bottom))] pt-2">{children}</div>
    </dialog>
  );
}
