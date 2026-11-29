"use client";

/**
 * Matches the 2-column (mobile) / 3-column (tablet) top-photo ProductCard anatomy 1:1
 * so replacing the skeleton with real menu items causes zero layout shift (CLS = 0).
 */
export function MenuSkeleton({ count = 6 }: { count?: number }) {
  return (
    <div className="mx-auto max-w-lg space-y-5 px-5 py-4 md:max-w-3xl md:px-6 lg:max-w-4xl" aria-busy="true" aria-live="polite">
      <div className="space-y-2.5 rounded-2xl border border-subtle bg-surface p-4">
        <div className="h-6 w-44 rounded-md cassy-shimmer" />
        <div className="h-4 w-60 max-w-full rounded-md cassy-shimmer" />
      </div>
      <div className="flex gap-2 overflow-hidden py-1">
        {[1, 2, 3, 4].map((chip) => (
          <div key={chip} className="h-11 w-24 shrink-0 rounded-full cassy-shimmer" />
        ))}
      </div>
      <div className="grid grid-cols-2 gap-3 md:grid-cols-3 md:gap-4">
        {Array.from({ length: count }).map((_, index) => (
          <div
            key={index}
            className="flex min-w-0 flex-col overflow-hidden rounded-2xl border border-subtle bg-surface"
          >
            <div className="aspect-square w-full cassy-shimmer" />
            <div className="flex flex-1 flex-col gap-2 p-3.5">
              <div className="h-4 w-4/5 rounded cassy-shimmer" />
              <div className="h-3 w-3/5 rounded cassy-shimmer" />
              <div className="mt-auto flex items-center justify-between gap-2 pt-2">
                <div className="h-5 w-20 rounded cassy-shimmer" />
                <div className="h-12 w-12 shrink-0 rounded-full cassy-shimmer" />
              </div>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
