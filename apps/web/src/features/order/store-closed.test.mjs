import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { id as messagesId } from "../../lib/messages.id.ts";
import { en as messagesEn } from "../../lib/messages.en.ts";

const REQUIRED_CLOSED_KEYS = [
  "closedTitle",
  "closedBody",
  "closedHoursTitle",
  "closedHoursBody",
  "closedPausedTitle",
  "closedPausedBody",
  "closedInactiveTitle",
  "closedInactiveBody",
  "closedDayLabel",
  "storeClosed",
  "storeClosedAction"
];

describe("StoreClosedBanner locale & closed_reason contract", () => {
  it("defines all closed-store keys in Indonesian locale with non-empty strings", () => {
    for (const key of REQUIRED_CLOSED_KEYS) {
      assert.equal(typeof messagesId[key], "string", `messagesId.${key} must be string`);
      assert.ok(messagesId[key].trim().length > 0, `messagesId.${key} must not be empty`);
    }
  });

  it("defines all closed-store keys in English locale with non-empty strings", () => {
    for (const key of REQUIRED_CLOSED_KEYS) {
      assert.equal(typeof messagesEn[key], "string", `messagesEn.${key} must be string`);
      assert.ok(messagesEn[key].trim().length > 0, `messagesEn.${key} must not be empty`);
    }
  });

  it("keeps outside_operating_hours copy distinct from cashier-shift closed copy", () => {
    assert.notEqual(messagesId.closedHoursTitle, messagesId.closedTitle);
    assert.notEqual(messagesEn.closedHoursTitle, messagesEn.closedTitle);
  });

  it("contains zero em-dash characters in closed-store copy (anti-slop policy)", () => {
    for (const key of REQUIRED_CLOSED_KEYS) {
      assert.equal(messagesId[key].includes("\u2014"), false, `em-dash found in messagesId.${key}`);
      assert.equal(messagesEn[key].includes("\u2014"), false, `em-dash found in messagesEn.${key}`);
    }
  });
});
