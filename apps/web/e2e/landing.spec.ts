import { expect, test } from "@playwright/test";

test("landing fits 390 × 844 and keeps the main actions visible", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");
  await page.evaluate(() => document.fonts.ready);

  await expect(page.getByRole("heading", { level: 1 })).toBeInViewport();
  await expect(page.getByRole("link", { name: "Untuk mitra gerai" })).toBeInViewport();
  await expect(page.getByRole("link", { name: "Layar antrean" })).toBeInViewport();
  await expect(page.getByRole("contentinfo")).toBeInViewport({ ratio: 1 });
  expect(await page.evaluate(() => document.documentElement.scrollHeight)).toBeLessThanOrEqual(844);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);

  await page.getByRole("button", { name: "English", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Food service POS and table ordering" })).toBeInViewport();
});
