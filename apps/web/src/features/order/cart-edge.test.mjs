import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { buildByItemSplits, cartReducer, optionNames, toOrderItems } from "./cart.ts";

describe("Cart & split-bill edge cases", () => {
  const baseLine = { productId: "p1", variantId: "v1", name: "Es Kopi Pandan", options: [], quantity: 1, notes: "" };

  it("removes item when quantity set to zero or negative", () => {
    let cart = cartReducer([], { type: "add", line: baseLine });
    cart = cartReducer(cart, { type: "setQuantity", key: cart[0].key, quantity: -1 });
    assert.equal(cart.length, 0);
  });

  it("merges identical modifier selections regardless of subOption order", () => {
    const a = { ...baseLine, options: [{ optionId: "milk", subOptionIds: ["oat", "ice"] }] };
    const b = { ...baseLine, options: [{ optionId: "milk", subOptionIds: ["ice", "oat"] }] };
    let cart = cartReducer([], { type: "add", line: a });
    cart = cartReducer(cart, { type: "add", line: b });
    assert.equal(cart.length, 1);
    assert.equal(cart[0].quantity, 2);
  });

  it("separates lines when notes differ", () => {
    const a = { ...baseLine, notes: "less ice" };
    const b = { ...baseLine, notes: "no sugar" };
    let cart = cartReducer([], { type: "add", line: a });
    cart = cartReducer(cart, { type: "add", line: b });
    assert.equal(cart.length, 2);
  });

  it("produces backend-compatible order items without client-computed price fields", () => {
    const cart = cartReducer([], { type: "add", line: baseLine });
    const payload = toOrderItems(cart);
    assert.equal(payload.length, 1);
    assert.equal("price" in payload[0], false, "client must never send authoritative price");
    assert.equal("total" in payload[0], false, "client must never send authoritative total");
  });

  it("handles malformed modifier snapshots fail-closed", () => {
    assert.deepEqual(optionNames(""), []);
    assert.deepEqual(optionNames("{broken"), []);
    assert.deepEqual(optionNames("null"), []);
  });

  it("returns empty splits when peopleCount < 2 or inputs are empty (fail-closed guard)", () => {
    assert.deepEqual(buildByItemSplits([], [], 2, {}, "Orang {n}"), []);
    assert.deepEqual(
      buildByItemSplits([baseLine], [{ id: "oi1", product_id: "p1", quantity: 1 }], 1, {}, "Orang {n}"),
      []
    );
  });
});
