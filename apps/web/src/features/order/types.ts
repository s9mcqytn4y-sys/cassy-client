export interface CatalogOption {
  id: string;
  name: string;
  price_delta: number;
  available: boolean;
  sub_groups?: CatalogGroup[];
}

export interface CatalogGroup {
  id: string;
  name: string;
  required: boolean;
  min: number;
  max: number;
  options: CatalogOption[];
}

export interface CatalogVariant {
  id: string;
  name: string;
  price: number;
  is_default: boolean;
  available: boolean;
}

export interface BundleSlot {
  id: string;
  name: string;
  quantity: number;
  display_order: number;
  product_ids: string[];
}

export interface GuestOrderSummary {
  id: string;
  order_number: string;
  queue_number: string;
  status: string;
  payment_status: string;
  total_amount: number;
  expires_at?: string;
  created_at: string;
}

export interface CatalogProduct {
  id: string;
  category_id: string | null;
  name: string;
  description?: string;
  badge_label?: string | null;
  prep_minutes?: number | null;
  recommended_product_ids?: string[];
  image_url?: string | null;
  available: boolean;
  sold_out_reason?: string | null;
  variants: CatalogVariant[];
  modifier_groups: CatalogGroup[];
  bundle_slots?: BundleSlot[];
}

export interface CatalogCategory {
  id: string;
  name: string;
}

export interface TableInfo {
  store_name: string;
  store_slug: string;
  table_number: string;
  label: string;
  ordering_open: boolean;
  closed_reason?: string;
  operating_hours?: Record<string, unknown>;
  // Guest methods the store enabled; older APIs omit it, which means QRIS only.
  payment_methods?: PayMethod[];
  // How the order reaches the guest; older APIs omit it, which means pickup.
  service_mode?: ServiceMode;
  // True only when the API has bill splitting on (W13); older APIs omit it.
  split_enabled?: boolean;
  // Shows "Panggil pelayan" when the store turned on the call_waiter flag; older APIs omit it.
  call_waiter_enabled?: boolean;
  // Per-store guest capability flags (P-08); missing keys default to true for backward compatibility.
  features?: Record<string, boolean>;
}

export function isFeatureEnabled(features: Record<string, boolean> | undefined, key: string, fallback = true): boolean {
  if (!features || !(key in features)) return fallback;
  return Boolean(features[key]);
}

/** One person's share of a split order; the token is shown once and never readable again. */
export interface SplitShareLink {
  split_number: number;
  label?: string;
  amount: number;
  token: string;
}

export type SplitMode = "full" | "equal" | "by_item";

export type ServiceMode = "pickup" | "table";

export type PayMethod = "qris" | "gopay" | "shopeepay" | "bank_transfer";

export type BankCode = "bca" | "bni" | "bri" | "mandiri" | "permata";

export interface StoreCms {
  primary_hex?: string;
  hero_banner_url?: string;
  hero_subtitle_id?: string;
  hero_subtitle_en?: string;
  announcement_banner_id?: string;
  announcement_banner_en?: string;
  hide_powered_by_badge?: boolean;
}

export interface QuoteLine {
  product_name: string;
  variant_name?: string;
  selected_options?: string;
  quantity: number;
  subtotal_amount: number;
}

export interface Quote {
  subtotal_amount: number;
  discount_amount: number;
  service_charge_amount: number;
  tax_amount: number;
  total_amount: number;
  quote_fingerprint: string;
  lines: QuoteLine[];
}

export interface PaymentInfo {
  id: string;
  method?: PayMethod;
  bank?: string;
  va_number?: string;
  biller_code?: string;
  bill_key?: string;
  qr_string?: string;
  deeplink_url?: string;
  expires_at?: string;
  amount: number;
}
