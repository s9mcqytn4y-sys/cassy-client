export interface SelectedOption {
  optionId: string;
  subOptionIds: string[];
}

export interface SelectedBundleItem {
  slotId: string;
  productId: string;
  variantId?: string;
  options: SelectedOption[];
  notes?: string;
}

export interface CartLine {
  key: string;
  productId: string;
  variantId?: string;
  name: string;
  options: SelectedOption[];
  bundleItems?: SelectedBundleItem[];
  quantity: number;
  notes: string;
  // Names of the chosen size and add-ons, kept for display so two lines of one product never look alike
  // while the quote loads. Never sent to the API; carts saved before this field fall back to the quote.
  details?: string[];
}

export type CartAction =
  | { type: "add"; line: Omit<CartLine, "key"> }
  | { type: "setQuantity"; key: string; quantity: number }
  | { type: "replace"; lines: CartLine[] }
  | { type: "clear" };

function serializeOptions(options: SelectedOption[]): string {
  return options
    .map((o) => `${o.optionId}(${[...o.subOptionIds].sort().join(",")})`)
    .sort()
    .join("|");
}

function lineKey(line: Omit<CartLine, "key">): string {
  const options = serializeOptions(line.options);
  const bundles = (line.bundleItems ?? [])
    .map((b) => `${b.slotId}:${b.productId}:${b.variantId ?? ""}:${serializeOptions(b.options)}:${b.notes ?? ""}`)
    .sort()
    .join(";");
  return [line.productId, line.variantId ?? "", options, bundles, line.notes].join("#");
}

export function cartReducer(state: CartLine[], action: CartAction): CartLine[] {
  switch (action.type) {
    case "add": {
      const key = lineKey(action.line);
      const existing = state.find((l) => l.key === key);
      if (existing) {
        return state.map((l) => (l.key === key ? { ...l, quantity: l.quantity + action.line.quantity } : l));
      }
      return [...state, { ...action.line, key }];
    }
    case "setQuantity":
      return action.quantity > 0
        ? state.map((l) => (l.key === action.key ? { ...l, quantity: action.quantity } : l))
        : state.filter((l) => l.key !== action.key);
    case "replace":
      return action.lines;
    case "clear":
      return [];
  }
}

interface OptionSnapshot {
  option_name?: string;
  sub_addons?: OptionSnapshot[];
}

// The quote returns selected_options as a JSON string of option snapshots.
export function optionNames(raw?: string): string[] {
  if (!raw) return [];
  try {
    const flatten = (list: OptionSnapshot[]): string[] =>
      list.flatMap((o) => [o.option_name ?? "", ...flatten(o.sub_addons ?? [])]);
    return flatten(JSON.parse(raw) as OptionSnapshot[]).filter(Boolean);
  } catch {
    return [];
  }
}

function mapModifiers(options: SelectedOption[]) {
  return options.map((o) => ({
    option_id: o.optionId,
    quantity: 1,
    sub_addons: o.subOptionIds.map((id) => ({ option_id: id, quantity: 1 }))
  }));
}

export function toOrderItems(lines: CartLine[]) {
  return lines.map((l) => ({
    product_id: l.productId,
    variant_id: l.variantId,
    quantity: l.quantity,
    notes: l.notes,
    modifiers: mapModifiers(l.options),
    ...(l.bundleItems?.length
      ? {
          bundle_items: l.bundleItems.map((b) => ({
            slot_id: b.slotId,
            product_id: b.productId,
            variant_id: b.variantId,
            modifiers: mapModifiers(b.options),
            ...(b.notes ? { notes: b.notes } : {})
          }))
        }
      : {})
  }));
}

/** Deterministic unit key `<lineKey>::<unitIdx>` for per-item split assignments. */
export function splitUnitKey(lineKey: string, unitIdx: number): string {
  return `${lineKey}::${unitIdx}`;
}

export interface SplitOrderItemRef {
  id: string;
  quantity: number;
  parent_order_item_id?: string | null;
}

/**
 * Aggregates per-unit person assignments into server `CloseTabInput.splits` payload,
 * preserving the invariant that `sum(quantity)` across splits equals each `orderItem.quantity`,
 * including when bundle lines expand into child or per-slot `order_items`.
 */
export function buildByItemSplits(
  lines: CartLine[],
  orderItems: SplitOrderItemRef[],
  peopleCount: number,
  unitAssignments: Record<string, number>,
  personLabelTemplate: string
): { label: string; items: { order_item_id: string; quantity: number }[] }[] {
  if (lines.length === 0 || orderItems.length === 0 || peopleCount < 2) return [];

  const buckets = Array.from({ length: peopleCount }, (_, pIdx) => ({
    label: personLabelTemplate.replace("{n}", String(pIdx + 1)),
    counts: new Map<string, number>()
  }));

  const addCount = (person: number, itemId: string, qty: number) => {
    if (qty <= 0) return;
    const prev = buckets[person].counts.get(itemId) ?? 0;
    buckets[person].counts.set(itemId, prev + qty);
  };

  // Resolve mapping from each CartLine index -> list of server orderItems belonging to that line.
  const lineGroups: SplitOrderItemRef[][] = [];
  const hasExplicitParents = orderItems.some((oi) => Boolean(oi.parent_order_item_id));
  if (hasExplicitParents) {
    const roots = orderItems.filter((oi) => !oi.parent_order_item_id);
    if (roots.length !== lines.length) return [];
    for (const root of roots) {
      const children = orderItems.filter((oi) => oi.parent_order_item_id === root.id);
      lineGroups.push([root, ...children]);
    }
  } else if (orderItems.length === lines.length) {
    for (const oi of orderItems) {
      lineGroups.push([oi]);
    }
  } else {
    const expectedSlotTotal = lines.reduce((sum, l) => sum + (l.bundleItems?.length ? l.bundleItems.length : 1), 0);
    const expectedWithParentTotal = lines.reduce((sum, l) => sum + (l.bundleItems?.length ? 1 + l.bundleItems.length : 1), 0);
    if (orderItems.length !== expectedSlotTotal && orderItems.length !== expectedWithParentTotal) {
      return [];
    }
    const includeParent = orderItems.length === expectedWithParentTotal;
    let cursor = 0;
    for (const line of lines) {
      const span = line.bundleItems?.length ? (includeParent ? 1 + line.bundleItems.length : line.bundleItems.length) : 1;
      lineGroups.push(orderItems.slice(cursor, cursor + span));
      cursor += span;
    }
  }

  let globalIdx = 0;
  lines.forEach((line, lineIdx) => {
    const group = lineGroups[lineIdx];
    if (!group || group.length === 0 || line.quantity <= 0) return;
    const unitPeople: number[] = [];
    for (let u = 0; u < line.quantity; u++) {
      const key = splitUnitKey(line.key, u);
      const raw = unitAssignments[key];
      const person = raw !== undefined && raw >= 0 && raw < peopleCount ? raw : globalIdx % peopleCount;
      unitPeople.push(person);
      globalIdx++;
    }
    for (const oi of group) {
      if (oi.quantity === line.quantity) {
        for (const person of unitPeople) {
          addCount(person, oi.id, 1);
        }
      } else if (oi.quantity > 0 && oi.quantity % line.quantity === 0) {
        const perUnit = oi.quantity / line.quantity;
        for (const person of unitPeople) {
          addCount(person, oi.id, perUnit);
        }
      } else {
        // Fallback exact distribution across assigned units so sum(quantity) === oi.quantity.
        const base = Math.floor(oi.quantity / line.quantity);
        let rem = oi.quantity - base * line.quantity;
        for (const person of unitPeople) {
          const extra = rem > 0 ? 1 : 0;
          if (rem > 0) rem--;
          addCount(person, oi.id, base + extra);
        }
      }
    }
  });

  return buckets
    .map((b) => ({
      label: b.label,
      items: Array.from(b.counts.entries()).map(([order_item_id, quantity]) => ({ order_item_id, quantity }))
    }))
    .filter((b) => b.items.length > 0);
}
