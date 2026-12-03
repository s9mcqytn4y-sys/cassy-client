"use client";

import { Plus, UtensilsCrossed } from "lucide-react";
import { useLocale } from "@/components/Providers";
import { formatIdr } from "@/lib/format";
import { ProductImage } from "./ProductImage";
import type { CatalogProduct } from "./types";

export function defaultVariant(product: CatalogProduct) {
  return product.variants.find((v) => v.is_default && v.available) ?? product.variants.find((v) => v.available);
}

interface ItemProps {
  product: CatalogProduct;
  canOrder: boolean;
  onOpen: () => void;
  onQuickAdd: () => void;
  eager?: boolean;
}

function useItem(product: CatalogProduct, canOrder: boolean) {
  const variant = defaultVariant(product);
  const soldOut = !product.available || !variant;
  const bundled = (product.bundle_slots?.length ?? 0) > 0;
  const needsChoice = product.variants.length > 1 || product.modifier_groups.length > 0 || bundled;
  return { variant, soldOut, bundled, needsChoice, showAdd: !soldOut && canOrder };
}

function AddButton({ product, needsChoice, onOpen, onQuickAdd }: { product: CatalogProduct; needsChoice: boolean; onOpen: () => void; onQuickAdd: () => void }) {
  const { t } = useLocale();
  return (
    <button
      type="button"
      aria-label={`${needsChoice ? t.choose : t.add} ${product.name}`}
      onClick={needsChoice ? onOpen : onQuickAdd}
      className="btn-primary h-12 w-12 shrink-0 rounded-full motion-safe:transition-transform motion-safe:active:scale-[0.94]"
    >
      <Plus size={20} strokeWidth={2.5} />
    </button>
  );
}

function Meta({
  soldOut,
  soldOutReason,
  bundled,
  needsChoice
}: {
  soldOut: boolean;
  soldOutReason?: string | null;
  bundled: boolean;
  needsChoice: boolean;
}) {
  const { t } = useLocale();
  if (soldOut) {
    return (
      <span className="line-clamp-1 text-xs font-semibold text-[var(--state-err-fg)]">
        {soldOutReason ? `${t.soldOut}: ${soldOutReason}` : t.soldOut}
      </span>
    );
  }
  if (bundled) return <span className="text-xs text-subink">{t.bundleChoose}</span>;
  return needsChoice ? <span className="text-xs text-subink">{t.hasOptions}</span> : null;
}

/** Photo card for sections where the outlet uploaded photos. The photo opens the details sheet. */
export function ProductCard({ product, canOrder, onOpen, onQuickAdd, eager = false }: ItemProps) {
  const { t } = useLocale();
  const item = useItem(product, canOrder);
  const badge = !item.soldOut ? product.badge_label : null;
  const details = `${t.details} ${product.name}`;
  return (
    <li className="flex min-w-0 flex-col overflow-hidden rounded-2xl border border-subtle bg-surface motion-safe:transition-shadow hover:shadow-sm">
      <button type="button" aria-label={badge ? `${details}, ${badge}` : details} onClick={onOpen} className={`relative block w-full ${item.soldOut ? "opacity-50 grayscale" : ""}`}>
        {product.image_url ? (
          <ProductImage src={product.image_url} alt="" width={320} height={320} eager={eager} className="aspect-square w-full" />
        ) : (
          <span aria-hidden="true" className="grid aspect-square w-full place-items-center bg-muted text-subink">
            <UtensilsCrossed size={40} strokeWidth={1.5} />
          </span>
        )}
        {badge ? (
          <span className="absolute left-2.5 top-2.5 rounded-full bg-brand px-2.5 py-0.5 text-[11px] font-bold tracking-tight text-brand-fg shadow-sm">
            {badge}
          </span>
        ) : null}
      </button>
      <div className="flex flex-1 flex-col gap-1.5 p-3.5">
        <h3 className="line-clamp-2 min-h-[2.5rem] text-[0.9375rem] font-semibold leading-snug text-ink">{product.name}</h3>
        {product.description ? <p className="line-clamp-2 text-xs leading-relaxed text-subink">{product.description}</p> : null}
        <Meta {...item} soldOutReason={product.sold_out_reason} />
        <div className="mt-auto flex items-center justify-between gap-2 pt-2">
          <p className="whitespace-nowrap text-base font-bold tabular-nums text-ink">{item.variant ? formatIdr(item.variant.price) : ""}</p>
          {item.showAdd ? <AddButton product={product} needsChoice={item.needsChoice} onOpen={onOpen} onQuickAdd={onQuickAdd} /> : null}
        </div>
      </div>
    </li>
  );
}

/** Text row for sections without photos, so the menu reads as a list instead of a wall of placeholders. */
export function ProductRow({ product, canOrder, onOpen, onQuickAdd }: ItemProps) {
  const item = useItem(product, canOrder);
  return (
    <li className="flex items-center gap-3 py-3">
      <button type="button" onClick={onOpen} className="min-w-0 flex-1 text-left">
        <span className="flex flex-wrap items-center gap-1.5 text-[0.9375rem] font-semibold leading-snug">
          <span>{product.name}</span>
          {product.badge_label && !item.soldOut ? (
            <span className="rounded-full bg-brand px-2 py-0.5 text-[11px] font-bold text-brand-fg">
              {product.badge_label}
            </span>
          ) : null}
        </span>
        {product.description ? <span className="mt-0.5 line-clamp-2 block text-sm text-subink">{product.description}</span> : null}
        <span className="mt-1 flex items-center gap-2">
          <span className="whitespace-nowrap text-base font-bold tabular-nums">{item.variant ? formatIdr(item.variant.price) : ""}</span>
          <Meta {...item} soldOutReason={product.sold_out_reason} />
        </span>
      </button>
      {item.showAdd ? <AddButton product={product} needsChoice={item.needsChoice} onOpen={onOpen} onQuickAdd={onQuickAdd} /> : null}
    </li>
  );
}
