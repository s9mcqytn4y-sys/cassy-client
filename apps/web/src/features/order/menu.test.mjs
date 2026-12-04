import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { menuSections, pickSmartPairings } from "./menu.ts";

const makeProduct = (id, category_id, overrides = {}) => ({
  id,
  category_id,
  name: id,
  available: true,
  variants: [{ id: `v-${id}`, is_default: true, available: true, price: 25000 }],
  modifier_groups: [],
  bundle_slots: [],
  recommended_product_ids: [],
  ...overrides
});

describe("Menu sectioning & smart pairing edge cases", () => {
  it("preserves category order, omits empty categories, and groups unknown categories last", () => {
    const sections = menuSections(
      [
        { id: "coffee", name: "Kopi" },
        { id: "empty", name: "Kosong" },
        { id: "pastry", name: "Pastry" }
      ],
      [
        makeProduct("croissant", "pastry"),
        makeProduct("latte", "coffee"),
        makeProduct("seasonal", null),
        makeProduct("legacy", "deleted_cat")
      ],
      "Lainnya"
    );
    assert.deepEqual(
      sections.map((s) => [s.id, s.products.map((p) => p.id)]),
      [
        ["coffee", ["latte"]],
        ["pastry", ["croissant"]],
        ["other", ["seasonal", "legacy"]]
      ]
    );
  });

  it("returns empty pairings when cart is empty or max <= 0", () => {
    const products = [makeProduct("latte", "coffee"), makeProduct("croissant", "pastry")];
    assert.deepEqual(pickSmartPairings(products, []), []);
    assert.deepEqual(pickSmartPairings(products, [{ productId: "latte" }], 0), []);
  });

  it("prioritizes server-configured recommended_product_ids and excludes complex or sold-out items", () => {
    const products = [
      makeProduct("latte", "coffee", { recommended_product_ids: ["soldout", "brownie", "complex"] }),
      makeProduct("soldout", "pastry", { available: false }),
      makeProduct("complex", "pastry", { modifier_groups: [{ id: "m1" }] }),
      makeProduct("brownie", "pastry"),
      makeProduct("toast", "food"),
      makeProduct("espresso", "coffee")
    ];
    const picked = pickSmartPairings(products, [{ productId: "latte" }], 2);
    assert.deepEqual(
      picked.map((p) => p.id),
      ["brownie", "toast"]
    );
  });
});
