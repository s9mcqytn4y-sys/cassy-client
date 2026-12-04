import { describe, it } from "node:test";
import assert from "node:assert/strict";
import {
  checkoutMessageKey,
  isFinal,
  moneyTaken,
  orderPhase,
  progressStep,
  readActiveOrder,
  reconnectDelay,
  safeDeeplink,
  writeActiveOrder
} from "./status.ts";

describe("Order status & payment phase state machine", () => {
  it("maps orderPhase fail-closed across payment and cancellation states", () => {
    assert.equal(orderPhase(null), "awaiting");
    assert.equal(orderPhase({ status: "pending_payment", payment_status: "unpaid" }), "awaiting");
    assert.equal(orderPhase({ status: "pending_payment", payment_status: "failed" }), "awaiting");
    assert.equal(orderPhase({ status: "queued", payment_status: "paid" }), "paid");
    assert.equal(orderPhase({ status: "served", payment_status: "partially_refunded" }), "paid");
    assert.equal(orderPhase({ status: "served", payment_status: "partial_chargeback" }), "paid");
    assert.equal(orderPhase({ status: "cancelled", payment_status: "paid" }), "cancelled");
    assert.equal(orderPhase({ status: "served", payment_status: "refunded" }), "refunded");
    assert.equal(orderPhase({ status: "served", payment_status: "chargeback" }), "refunded");
  });

  it("detects moneyTaken only when settlement or partial refund occurred", () => {
    assert.equal(moneyTaken({ payment_status: "paid" }), true);
    assert.equal(moneyTaken({ payment_status: "partially_refunded" }), true);
    assert.equal(moneyTaken({ payment_status: "expired" }), false);
    assert.equal(moneyTaken(null), false);
  });

  it("maps all known backend checkout error codes and falls back safely", () => {
    const known = [
      ["GUEST_SESSION_EXPIRED", "sessionExpired"],
      ["QUOTE_CHANGED", "priceChanged"],
      ["UNAVAILABLE", "itemUnavailable"],
      ["QR_ORDERING_PAUSED", "orderingPaused"],
      ["STORE_CLOSED", "storeClosed"],
      ["TABLE_INACTIVE", "tableInactive"],
      ["UNPAID_ORDER_LIMIT", "unpaidLimit"],
      ["TOO_MANY_REQUESTS", "tooManyAttempts"],
      ["INVALID_PAYMENT", "methodUnavailable"],
      ["MAINTENANCE", "maintenanceShort"]
    ];
    for (const [code, expected] of known) {
      assert.equal(checkoutMessageKey(code), expected);
    }
    assert.equal(checkoutMessageKey("UNKNOWN_CODE"), "checkoutFailed");
    assert.equal(checkoutMessageKey(12345), "checkoutFailed");
  });

  it("enforces strict wallet deeplink allowlist against XSS and open-redirect schemes", () => {
    assert.equal(safeDeeplink("https://simulator.sandbox.midtrans.com/pay/1"), "https://simulator.sandbox.midtrans.com/pay/1");
    assert.equal(safeDeeplink("gojek://gopay/merchanttransfer?tref=1"), "gojek://gopay/merchanttransfer?tref=1");
    assert.equal(safeDeeplink("shopeeid://pay?id=1"), "shopeeid://pay?id=1");
    assert.equal(safeDeeplink("http://evil.example/phish"), null);
    assert.equal(safeDeeplink("javascript:alert(document.cookie)"), null);
    assert.equal(safeDeeplink("  JaVaScRiPt:alert(1)"), null);
    assert.equal(safeDeeplink("data:text/html,<script>alert(1)</script>"), null);
    assert.equal(safeDeeplink("vbscript:msgbox(1)"), null);
    assert.equal(safeDeeplink("not a url"), null);
    assert.equal(safeDeeplink(""), null);
  });

  it("computes kitchen progressStep, isFinal, and capped exponential reconnectDelay", () => {
    assert.deepEqual(["queued", "preparing", "ready", "served", "completed", undefined].map(progressStep), [0, 1, 2, 3, 3, 0]);
    assert.equal(isFinal({ status: "preparing", payment_status: "paid" }), false);
    assert.equal(isFinal({ status: "served", payment_status: "paid" }), true);
    assert.equal(isFinal({ status: "cancelled", payment_status: "expired" }), true);
    assert.equal(isFinal({ status: "queued", payment_status: "refunded" }), true);
    assert.equal(reconnectDelay(0), 1000);
    assert.equal(reconnectDelay(4), 16000);
    assert.equal(reconnectDelay(10), 30000);
  });

  it("drops corrupt or expired activeOrder records in localStorage", () => {
    const store = new Map();
    globalThis.localStorage = {
      getItem: (k) => store.get(k) ?? null,
      setItem: (k, v) => store.set(k, v),
      removeItem: (k) => store.delete(k)
    };
    store.set("cassy_active_order_BAD", "{not-json");
    assert.equal(readActiveOrder("BAD"), null);

    const active = { order: { id: "o1", tracking: "trk", payKey: "pay_1" }, payment: null };
    writeActiveOrder("OK", active, 1000);
    assert.deepEqual(readActiveOrder("OK", 1000 + 3 * 60 * 60 * 1000), active);
    assert.equal(readActiveOrder("OK", 1000 + 3 * 60 * 60 * 1000 + 1), null);
    assert.equal(store.has("cassy_active_order_OK"), false);
  });
});
