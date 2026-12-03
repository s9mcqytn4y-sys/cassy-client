"use client";

import Link from "next/link";
import { CassyWordmark } from "./CassyLogo";
import { useLocale } from "./Providers";

export function HomeLanding() {
  const { t: copy } = useLocale();
  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-5 px-5 py-5 text-ink sm:gap-8 sm:py-10">
      <header className="border-b border-subtle pb-4">
        <CassyWordmark height={28} />
      </header>

      <section className="space-y-4 rounded-2xl bg-surface p-5 sm:p-8">
        <h1 className="text-balance text-3xl font-bold tracking-tight sm:text-5xl">
          {copy.landingTitle}
        </h1>
        <p className="max-w-xl text-sm leading-relaxed text-subink sm:text-base">
          {copy.landingGuest}
        </p>
        <div className="flex flex-wrap gap-3">
          <Link
            href="/legal/mitra"
            className="inline-flex min-h-[48px] items-center rounded-xl bg-cassy px-4 text-sm font-semibold text-cassy-fg"
          >
            {copy.landingPartner}
          </Link>
          <Link
            href="/antrean"
            className="inline-flex min-h-[48px] items-center rounded-xl border border-subtle px-4 text-sm font-semibold"
          >
            {copy.landingQueue}
          </Link>
        </div>
      </section>

      <section className="space-y-2 border-t border-subtle pt-4">
        <h2 className="font-semibold">{copy.landingPaymentsTitle}</h2>
        <p className="max-w-xl text-sm leading-relaxed text-subink">{copy.landingPayments}</p>
      </section>
    </div>
  );
}
