import { test, expect, type Page } from "@playwright/test";
import { CATALOG, QUOTE, json, mockCheckout, mockStore } from "./mocks";

test("tamu memesan, membayar QRIS, dan melihat status", async ({ page }) => {
  await mockStore(page);
  let tracked = "unpaid";
  let orderBody: Record<string, unknown> = {};
  await page.route("**/api/v1/public/guest/orders", (r) => {
    orderBody = r.request().postDataJSON();
    expect(r.request().headers()["x-csrf-protection"]).toBe("1");
    return r.fulfill(json({ order: { id: "o1", order_number: "A-014" }, tracking_token: "trk" }, 201));
  });
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) => {
    tracked = "paid";
    return r.fulfill(json({ payment: { id: "p1", qr_string: "00020101", amount: 28750 } }, 201));
  });
  await page.route("**/api/v1/public/guest/ws-ticket", (r) => r.fulfill(json({}, 503)));
  await page.route("**/api/v1/public/orders/track/trk", (r) =>
    r.fulfill(json({ status: "preparing", payment_status: tracked, order_number: "A-014" }))
  );

  await page.goto("/order/T1");
  await expect(page.getByRole("heading", { level: 1, name: "Kopi Senja" })).toBeVisible();
  await expect(page.getByText("Habis")).toBeVisible();

  await page.getByRole("button", { name: "Tambah Croissant" }).click();
  await page.getByRole("button", { name: /Lihat keranjang/ }).click();
  await expect(page.getByRole("dialog")).toContainText("Rp 28.750");

  await page.getByLabel("Nama pemesan").fill("Rani");
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  expect(orderBody.customer_name).toBe("Rani");
  expect(orderBody.expected_quote_fingerprint).toBe("fp");

  await expect(page.getByRole("heading", { name: "Pembayaran diterima" })).toBeVisible({ timeout: 15000 });
  await expect(page.getByText("A-014")).toBeVisible();
  await expect(page.getByRole("list", { name: "Perjalanan pesanan" }).locator('[aria-current="step"]')).toHaveText("Sedang disiapkan");
});

test("pilihan wajib harus diisi sebelum masuk keranjang", async ({ page }) => {
  await mockStore(page);
  await page.goto("/order/T1");
  await page.getByRole("button", { name: "Pilih Caffe Latte" }).click();
  await page.getByRole("button", { name: "Masukkan keranjang" }).click();
  await expect(page.getByText("Lengkapi pilihan")).toBeVisible();
  await page.getByLabel(/Oat/).check();
  await page.getByRole("button", { name: "Masukkan keranjang" }).click();
  await expect(page.getByRole("button", { name: /Lihat keranjang \(1 item\)/ })).toBeVisible();
});

test("tombol kembali menutup sheet tanpa meninggalkan menu", async ({ page }) => {
  await mockStore(page);
  await page.goto("/order/T1");
  await page.getByRole("button", { name: "Pilih Caffe Latte" }).click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await page.goBack();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.getByRole("heading", { level: 1, name: "Kopi Senja" })).toBeVisible();
});

test("meja tutup tetap menampilkan menu dan jam operasional tanpa tombol pesan", async ({ page }) => {
  await mockStore(page, {
    ordering_open: false,
    closed_reason: "store_closed",
    operating_hours: {
      mon: "08:00 - 22:00",
      tue: "08:00 - 22:00",
      wed: "08:00 - 22:00",
      thu: "08:00 - 22:00",
      fri: "08:00 - 23:00",
      sat: "09:00 - 23:00",
      sun: "09:00 - 22:00"
    }
  });
  await page.goto("/order/T1");
  await expect(page.getByText("Gerai belum membuka pemesanan")).toBeVisible();
  await expect(page.getByText(/Jam buka hari ini/)).toBeVisible();
  await expect(page.getByText("Croissant")).toBeVisible();
  await expect(page.getByRole("button", { name: "Tambah Croissant" })).toHaveCount(0);
});

test("QR tidak dikenal menampilkan arahan ke staf", async ({ page }) => {
  await page.route("**/api/v1/public/qr/BAD", (r) => r.fulfill(json({ error: "x" }, 404)));
  await page.goto("/order/BAD");
  await expect(page.getByText("Meja tidak ditemukan")).toBeVisible();
});

test("warna gerai dipakai", async ({ page }) => {
  await mockStore(page, {}, { primary_hex: "#0B5D3B" });
  await page.goto("/order/T1");
  const add = page.getByRole("button", { name: "Tambah Croissant" });
  await expect(add).toHaveCSS("background-color", "rgb(11, 93, 59)");
});

// Without a valid outlet colour the guest app falls back to neutral ink, not a Cassy or coffee colour (PRD v4 Q9).
test("nilai warna yang tidak valid diabaikan", async ({ page }) => {
  await mockStore(page, {}, { primary_hex: "red;}" });
  await page.goto("/order/T1");
  await expect(page.getByRole("button", { name: "Tambah Croissant" })).toHaveCSS("background-color", "rgb(23, 33, 30)");
});

// Neither white (3.77:1) nor ink (4.37:1) text reaches 4.5:1 on this tomato red.
test("warna gerai yang tidak terbaca jatuh ke tinta netral", async ({ page }) => {
  await mockStore(page, {}, { primary_hex: "#E0563C" });
  await page.goto("/order/T1");
  await expect(page.getByRole("button", { name: "Tambah Croissant" })).toHaveCSS("background-color", "rgb(23, 33, 30)");
});

async function addAndOpenCart(page: Page) {
  await page.goto("/order/T1");
  await page.getByRole("button", { name: "Tambah Croissant" }).click();
  await page.getByRole("button", { name: /Lihat keranjang/ }).click();
  await expect(page.getByRole("dialog")).toContainText("Rp 28.750");
}

test("reload di layar bayar menampilkan QR yang sama tanpa pesanan baru", async ({ page }) => {
  await mockStore(page);
  let orderPosts = 0;
  let paymentPosts = 0;
  let sessionPosts = 0;
  await page.route("**/api/v1/public/qr/T1/session", (r) => {
    sessionPosts += 1;
    return r.fulfill(json({ table_number: "A1" }, 201));
  });
  await page.route("**/api/v1/public/guest/orders", (r) => {
    if (r.request().method() === "GET") return r.fulfill(json({ orders: [{ id: "o1" }] }));
    orderPosts += 1;
    return r.fulfill(json({ order: { id: "o1", order_number: "A-015" }, tracking_token: "trk" }, 201));
  });
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) => {
    paymentPosts += 1;
    return r.fulfill(json({ payment: { id: "p1", qr_string: "00020101", amount: 28750 } }, 201));
  });
  await page.route("**/api/v1/public/guest/ws-ticket", (r) => r.fulfill(json({}, 503)));
  await page.route("**/api/v1/public/orders/track/trk", (r) => r.fulfill(json({ status: "pending_payment", payment_status: "unpaid" })));

  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("heading", { name: "Pindai QRIS" })).toBeVisible();

  await page.reload();
  await expect(page.getByRole("heading", { name: "Pindai QRIS" })).toBeVisible();
  await expect(page.locator("svg").first()).toBeVisible();
  expect(orderPosts).toBe(1);
  expect(paymentPosts).toBe(1);
  expect(sessionPosts).toBe(1);

  await page.getByRole("button", { name: "Kembali ke menu" }).click();
  await expect(page.getByRole("button", { name: /Lihat keranjang/ })).toHaveCount(0);
  await page.getByRole("button", { name: "Lanjutkan pembayaran" }).click();
  await expect(page.getByRole("heading", { name: "Pindai QRIS" })).toBeVisible();
});

for (const [code, status, message] of [
  ["QUOTE_CHANGED", 409, "Harga berubah"],
  ["UNAVAILABLE", 409, "baru saja habis"],
  ["UNPAID_ORDER_LIMIT", 409, "pesanan sebelumnya"],
  ["QR_ORDERING_PAUSED", 409, "dihentikan"],
  ["STORE_CLOSED", 409, "Gerai sedang tutup"],
  ["GUEST_SESSION_EXPIRED", 401, "Tekan Bayar sekali lagi"],
  ["MAINTENANCE", 503, "pemeliharaan singkat"]
] as const) {
  test(`kode ${code} memberi pesan yang tepat dan keranjang tetap utuh`, async ({ page }) => {
    await mockStore(page);
    await page.route("**/api/v1/public/guest/orders", (r) => r.fulfill(json({ code, error: "x" }, status)));
    await addAndOpenCart(page);
    await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
    await expect(page.getByRole("dialog").getByRole("alert")).toContainText(message);
    await expect(page.getByRole("dialog")).toContainText("Croissant");
  });
}

test("pesanan batal tidak tampil sebagai diterima", async ({ page }) => {
  await mockStore(page);
  await page.route("**/api/v1/public/guest/orders", (r) => r.fulfill(json({ order: { id: "o1", order_number: "A-016" }, tracking_token: "trk" }, 201)));
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) => r.fulfill(json({ payment: { id: "p1", qr_string: "00020101", amount: 28750 } }, 201)));
  await page.route("**/api/v1/public/guest/ws-ticket", (r) => r.fulfill(json({}, 503)));
  await page.route("**/api/v1/public/orders/track/trk", (r) => r.fulfill(json({ status: "cancelled", payment_status: "paid", order_number: "A-016" })));
  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("heading", { name: "Pesanan dibatalkan" })).toBeVisible();
  await expect(page.getByText("pengembalian dana")).toBeVisible();
  await expect(page.getByText("Pesanan diterima")).toHaveCount(0);
});

test("tab ditutup sebelum bayar: membuka URL meja lagi menampilkan QR yang sama", async ({ context, page }) => {
  await mockStore(page);
  await mockCheckout(page);
  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("heading", { name: "Pindai QRIS" })).toBeVisible();
  // The record is written in an effect after paint; close the tab only once it is stored.
  await expect
    .poll(() => page.evaluate(() => Object.keys(localStorage).some((k) => k.startsWith("cassy_active_order_"))))
    .toBe(true);
  await page.close();

  const again = await context.newPage();
  await mockStore(again);
  let orderPosts = 0;
  await mockCheckout(again);
  await again.route("**/api/v1/public/guest/orders", (r) => {
    if (r.request().method() === "GET") return r.fulfill(json({ orders: [{ id: "o1" }] }));
    orderPosts += 1;
    return r.fulfill(json({ order: { id: "o2" } }, 201));
  });
  await again.goto("/order/T1");
  await expect(again.getByRole("heading", { name: "Pindai QRIS" })).toBeVisible();
  expect(orderPosts).toBe(0);
});

test("menu satu daftar: tap kategori melompat ke bagiannya", async ({ page }) => {
  await mockStore(page);
  const breads = Array.from({ length: 8 }, (_, i) => ({
    id: `b${i}`,
    category_id: "bread",
    name: `Roti ${i + 1}`,
    available: true,
    variants: [{ id: `vb${i}`, name: "Reguler", price: 18000, is_default: true, available: true }],
    modifier_groups: []
  }));
  await page.route("**/api/v1/public/stores/senja/catalog", (r) =>
    r.fulfill(json({ categories: [...CATALOG.categories, { id: "bread", name: "Roti" }], products: [...CATALOG.products, ...breads] }))
  );
  await page.goto("/order/T1");
  await expect(page.getByRole("heading", { level: 2, name: "Kopi" })).toBeVisible();
  const nav = page.getByRole("navigation", { name: "Kategori menu" });
  await nav.getByRole("button", { name: "Roti" }).click();
  await expect(page.getByRole("heading", { level: 2, name: "Roti" })).toBeInViewport();
  await expect(nav.getByRole("button", { name: "Roti" })).toHaveAttribute("aria-current", "true");
});

test("pesanan siap: toast muncul dan langkah siap diberi jam", async ({ page }) => {
  await mockStore(page);
  let status = "preparing";
  await mockCheckout(page);
  await page.route("**/api/v1/public/orders/track/trk", (r) =>
    r.fulfill(json({ status, payment_status: "paid", order_number: "A-014" }))
  );
  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("heading", { name: "Pembayaran diterima" })).toBeVisible();
  const result = page.getByRole("heading", { name: "Pembayaran diterima" }).locator("xpath=../preceding-sibling::span[1]");
  await expect(result).toHaveCSS("animation-name", "pop");
  await expect(result).toHaveCSS("animation-duration", "0.3s");

  status = "ready";
  // Back online makes the tracker check at once instead of waiting for the 10 s poll.
  await page.evaluate(() => window.dispatchEvent(new Event("online")));
  const toast = page.getByRole("status").filter({ hasText: "Pesanan Anda siap diambil" });
  await expect(toast).toBeVisible();
  // Feedback is 150 ms, the payment result 300 ms (N10).
  await expect(toast.locator("p")).toHaveCSS("animation-name", "enter");
  await expect(toast.locator("p")).toHaveCSS("animation-duration", "0.15s");
  await expect(page.getByRole("list", { name: "Perjalanan pesanan" }).locator("li").nth(2)).toContainText(/\d{2}[.:]\d{2}/);
});

test("mode antar meja: empat langkah, toast saat diantar, pilihan bunyi diingat", async ({ page }) => {
  await mockStore(page, { service_mode: "table" });
  let status = "ready";
  await mockCheckout(page);
  await page.route("**/api/v1/public/orders/track/trk", (r) =>
    r.fulfill(json({ status, payment_status: "paid", order_number: "A-014" }))
  );
  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  const steps = page.getByRole("list", { name: "Perjalanan pesanan" }).locator("li");
  await expect(steps).toHaveCount(4);
  await expect(page.getByText("Status: Sedang diantar ke meja Anda")).toBeVisible();
  // Ready means "on its way" here, so the pickup toast must not fire.
  await expect(page.getByText("Pesanan Anda siap diambil")).toHaveCount(0);

  await page.getByRole("button", { name: "Matikan bunyi" }).click();
  await expect(page.getByRole("button", { name: "Nyalakan bunyi" })).toBeVisible();
  expect(await page.evaluate(() => localStorage.getItem("cassy_sound_off"))).toBe("1");

  status = "served";
  await page.evaluate(() => window.dispatchEvent(new Event("online")));
  await expect(page.getByRole("status").filter({ hasText: "Pesanan sudah diantar" })).toBeVisible();
  await expect(steps.nth(3)).toHaveAttribute("aria-current", "step");
});

test("koneksi putus menampilkan banner dan hilang saat tersambung", async ({ page, context }) => {
  await mockStore(page);
  await page.goto("/order/T1");
  await expect(page.getByRole("heading", { level: 1, name: "Kopi Senja" })).toBeVisible();
  await context.setOffline(true);
  await expect(page.getByRole("alert").filter({ hasText: "Koneksi terputus" })).toBeVisible();
  await context.setOffline(false);
  await expect(page.getByText("Koneksi terputus")).toHaveCount(0);
});

test("animasi hasil bayar mati saat reduced motion", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await mockStore(page);
  await mockCheckout(page, { status: "queued", payment_status: "paid" });
  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  const icon = page.getByRole("heading", { name: "Pembayaran diterima" }).locator("xpath=../preceding-sibling::span[1]");
  await expect(icon).toHaveCSS("animation-name", "none");
  await expect(page.getByRole("button", { name: "Pesan lagi" })).toHaveCSS("transition-duration", "0s");
});

test("judul tab tetap nama gerai dan meja setelah tamu berinteraksi", async ({ page }) => {
  await mockStore(page);
  await page.goto("/order/T1");
  await expect(page).toHaveTitle("Kopi Senja | Meja A1");
  await page.getByRole("button", { name: "Tambah Croissant" }).click();
  await page.getByRole("button", { name: /Lihat keranjang/ }).click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await expect(page).toHaveTitle("Kopi Senja | Meja A1");
});

test("keranjang tidak menampilkan varian tunggal", async ({ page }) => {
  await mockStore(page);
  await addAndOpenCart(page);
  await expect(page.getByRole("dialog")).not.toContainText("Reguler");
});

test("bayar dengan GoPay membuka aplikasi lalu bisa pindah ke QRIS", async ({ page }) => {
  await mockStore(page, { payment_methods: ["qris", "gopay", "shopeepay"] });
  await mockCheckout(page);
  const bodies: { method?: string; idempotency_key?: string }[] = [];
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) => {
    const body = r.request().postDataJSON();
    bodies.push(body);
    return body.method === "gopay"
      ? r.fulfill(json({ payment: { id: "p2", method: "gopay", amount: 28750, deeplink_url: "gojek://gopay/merchanttransfer?tref=1" } }, 201))
      : r.fulfill(json({ payment: { id: "p3", method: "qris", qr_string: "00020101", amount: 28750 } }, 201));
  });

  await addAndOpenCart(page);
  await page.getByRole("dialog").getByText("GoPay", { exact: true }).click();
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("link", { name: "Buka aplikasi untuk membayar" })).toHaveAttribute("href", "gojek://gopay/merchanttransfer?tref=1");
  expect(bodies[0].method).toBe("gopay");

  await page.getByRole("button", { name: "Bayar dengan metode lain" }).click();
  const switcher = page.getByRole("dialog", { name: "Pilih metode pembayaran" });
  await switcher.getByText("QRIS", { exact: true }).click();
  await switcher.getByRole("button", { name: "Gunakan metode ini" }).click();
  await expect(page.getByRole("heading", { name: "Pindai QRIS" })).toBeVisible();
  expect(bodies[1].method).toBe("qris");
  expect(bodies[1].idempotency_key).not.toBe(bodies[0].idempotency_key);
});

test("deeplink berbahaya tidak dijadikan tautan", async ({ page }) => {
  await mockStore(page, { payment_methods: ["qris", "shopeepay"] });
  await mockCheckout(page);
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) =>
    r.fulfill(json({ payment: { id: "p2", method: "shopeepay", amount: 28750, deeplink_url: "javascript:alert(1)" } }, 201))
  );
  await addAndOpenCart(page);
  await page.getByRole("dialog").getByText("ShopeePay", { exact: true }).click();
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("heading", { name: "ShopeePay" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Buka aplikasi untuk membayar" })).toHaveCount(0);
  await expect(page.getByText("Metode ini sedang tidak tersedia")).toBeVisible();
});

test("URL yang tidak ada menampilkan arahan pindai ulang", async ({ page }) => {
  await page.goto("/tidak-ada");
  await expect(page.getByRole("heading", { name: "Halaman tidak ditemukan" })).toBeVisible();
});

test("field nama menjelaskan tujuan data dan menaut privasi", async ({ page }) => {
  await mockStore(page);
  await addAndOpenCart(page);
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText("memanggil atau mengantar pesanan")).toBeVisible();
  await expect(dialog.getByRole("link", { name: "Ketentuan dan privasi" })).toHaveAttribute("href", "/legal");
});

test("keranjang: menu sama dengan pilihan beda jadi dua baris berlabel jelas sebelum total dihitung", async ({ page }) => {
  await mockStore(page);
  const latte = {
    id: "latte",
    category_id: "coffee",
    name: "Caffe Latte",
    available: true,
    variants: [
      { id: "v-r", name: "Reguler", price: 32000, is_default: true, available: true },
      { id: "v-b", name: "Besar", price: 38000, is_default: false, available: true }
    ],
    modifier_groups: [
      {
        id: "milk",
        name: "Susu",
        required: true,
        min: 1,
        max: 1,
        options: [
          { id: "oat", name: "Oat", price_delta: 6000, available: true },
          { id: "almond", name: "Almond", price_delta: 7000, available: true }
        ]
      }
    ]
  };
  await page.route("**/api/v1/public/stores/senja/catalog", (r) => r.fulfill(json({ categories: CATALOG.categories, products: [latte] })));
  // The quote never answers: the cart must still tell the two lines apart on its own.
  await page.route("**/api/v1/public/stores/senja/orders/quote", () => {});
  await page.goto("/order/T1");

  for (const [size, milk] of [["Reguler", "Oat"], ["Besar", "Almond"]]) {
    await page.getByRole("button", { name: "Pilih Caffe Latte" }).click();
    await page.getByLabel(new RegExp(size)).check();
    await page.getByLabel(new RegExp(milk)).check();
    await page.getByRole("button", { name: "Masukkan keranjang" }).click();
  }
  await page.getByRole("button", { name: /Lihat keranjang/ }).click();
  const rows = page.getByRole("dialog").getByRole("listitem");
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0)).toContainText("Reguler, Oat");
  await expect(rows.nth(1)).toContainText("Besar, Almond");
  await expect(page.getByRole("button", { name: "Tambah Caffe Latte, Besar, Almond" })).toBeVisible();
});

test.describe("footer di dasar layar 390 x 844", () => {
  test.use({ viewport: { width: 390, height: 844 } });

  const footerBottom = (page: import("@playwright/test").Page) =>
    page.evaluate(() => Math.round(document.querySelector("footer")!.getBoundingClientRect().bottom + scrollY));

  test("halaman pendek: footer menempel di bawah", async ({ page }) => {
    await page.goto("/");
    await expect(page.locator("footer")).toBeVisible();
    expect(await footerBottom(page)).toBe(844);
  });

  test("bar keranjang tidak menutupi tautan footer", async ({ page }) => {
    await mockStore(page);
    await page.goto("/order/T1");
    await page.getByRole("button", { name: "Tambah Croissant" }).click();
    await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
    const link = page.locator("footer").getByRole("link", { name: "Ketentuan dan privasi" });
    const bar = page.locator("[data-cart-bar]");
    const linkBox = (await link.boundingBox())!;
    const barBox = (await bar.boundingBox())!;
    // The dock sits in the flow above the footer, so the link must clear it on one side.
    expect(linkBox.y + linkBox.height <= barBox.y || linkBox.y >= barBox.y + barBox.height).toBe(true);
  });
});

test.describe("halaman struk dari email", () => {
  const RECEIPT = {
    store: { name: "Kopi Senja" },
    order_number: "A-014",
    status: "preparing",
    payment_status: "paid",
    issued_at: "2026-11-11T03:00:00Z",
    lines: [{ name: "Caffe Latte", variant: "Besar", options: ["Oat"], quantity: 2, amount: 76000 }],
    subtotal_amount: 76000,
    discount_amount: 0,
    service_charge_amount: 3800,
    tax_amount: 7600,
    total_amount: 87400,
    payments: [{ method: "gopay" }, { method: "gopay" }]
  };

  test("menampilkan rincian dan status pesanan, tanpa diindeks", async ({ page }) => {
    await page.route("**/api/v1/public/receipts/rt1", (r) => r.fulfill(json(RECEIPT)));
    await page.goto("/receipts/rt1");
    await expect(page.getByRole("heading", { level: 1, name: "Kopi Senja" })).toBeVisible();
    await expect(page.getByText("A-014")).toBeVisible();
    await expect(page.getByText("Status: Sedang disiapkan")).toBeVisible();
    await expect(page.getByText("2 x Caffe Latte")).toBeVisible();
    await expect(page.getByText("Besar, Oat")).toBeVisible();
    await expect(page.getByText("Rp 87.400")).toBeVisible();
    await expect(page.getByText("Dibayar dengan: GoPay", { exact: true })).toBeVisible();
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
  });

  test("tautan salah atau kedaluwarsa memberi arahan ke staf", async ({ page }) => {
    await page.route("**/api/v1/public/receipts/old", (r) =>
      r.fulfill(json({ code: "RECEIPT_LINK_INVALID", error: "Tautan struk tidak valid atau sudah kedaluwarsa." }, 404))
    );
    await page.goto("/receipts/old");
    await expect(page.getByRole("heading", { name: "Tautan struk tidak berlaku" })).toBeVisible();
    await expect(page.getByText("Minta struk baru ke staf gerai.")).toBeVisible();
  });
});

test("pemeliharaan saat tamu sudah di halaman: coba lagi menampilkan pesan pemeliharaan", async ({ page }) => {
  let maintenance = false;
  await mockStore(page);
  await page.route("**/api/v1/public/qr/T1", (r) =>
    maintenance
      ? r.fulfill(json({ code: "MAINTENANCE", error: "Sedang ada pemeliharaan singkat." }, 503))
      : r.fulfill(json({ store_name: "Kopi Senja", store_slug: "senja", table_number: "A1", label: "Meja A1", ordering_open: true }))
  );
  await page.route("**/api/v1/public/stores/senja/catalog", (r) => r.abort());
  await page.goto("/order/T1");
  await expect(page.getByRole("button", { name: "Coba lagi" })).toBeVisible();
  maintenance = true;
  await page.getByRole("button", { name: "Coba lagi" }).click();
  await expect(page.getByText("Sedang ada pemeliharaan singkat")).toBeVisible();
  await expect(page.getByText("Pesanan yang sudah dibayar tetap aman")).toBeVisible();
});

test.describe("bagi tagihan (W13, di belakang split_enabled)", () => {
  test("tanpa flag, keranjang tidak menawarkan bagi rata", async ({ page }) => {
    await mockStore(page);
    await addAndOpenCart(page);
    await expect(page.getByRole("radio", { name: "Bagi rata" })).toHaveCount(0);
  });

  test("dengan flag: bagi tiga, tanpa membuat QR pembayaran, status per bagian terlihat", async ({ page }) => {
    await mockStore(page, { split_enabled: true });
    await mockCheckout(page);
    let paymentCalls = 0;
    await page.route("**/api/v1/public/guest/orders/o1/payments", (r) => {
      paymentCalls += 1;
      return r.fulfill(json({}, 500));
    });
    let splitBody: unknown = null;
    let firstPaid = false;
    await page.route("**/api/v1/public/guest/orders/o1/splits", (r) => {
      if (r.request().method() === "POST") {
        splitBody = r.request().postDataJSON();
        return r.fulfill(
          json({
            links: [1, 2, 3].map((n) => ({ split_number: n, label: `Split ${n}/3`, amount: n === 1 ? 9584 : 9583, token: `tok${n}` }))
          }, 201)
        );
      }
      return r.fulfill(json({ splits: [1, 2, 3].map((n) => ({ split_number: n, status: n === 1 && firstPaid ? "paid" : "unpaid" })) }));
    });
    await addAndOpenCart(page);
    await page.getByRole("radio", { name: "Bagi rata" }).click();
    await page.getByRole("button", { name: "Tambah Jumlah orang" }).click();
    await page.getByRole("button", { name: "Bagi tagihan Rp 28.750" }).click();

    await expect(page.getByRole("heading", { name: "Bagi tagihan" })).toBeVisible();
    expect(splitBody).toEqual({ strategy: "equal", split_count: 3 });
    expect(paymentCalls).toBe(0);
    const shares = page.getByRole("listitem");
    await expect(shares).toHaveCount(3);
    await expect(shares.nth(0)).toContainText("Rp 9.584");
    await expect(shares.nth(1).getByRole("link", { name: "Bayar bagian ini" })).toHaveAttribute("href", /\/bagian\/tok2$/);

    await shares.nth(2).getByRole("button", { name: "Tampilkan QR" }).click();
    await expect(shares.nth(2).getByTestId("split-qr-code").locator("svg").first()).toBeVisible();

    firstPaid = true;
    await expect(shares.nth(0)).toContainText("Lunas", { timeout: 8000 });
  });

  test("pemegang tautan membayar bagiannya dengan QRIS sampai lunas", async ({ page }) => {
    let status = "unpaid";
    let body: unknown = null;
    await page.route("**/api/v1/public/split-shares/tok2", (r) =>
      r.fulfill(json({ store_name: "Kopi Senja", label: "Split 2/3", amount: 9583, status }))
    );
    await page.route("**/api/v1/public/split-shares/tok2/payments", (r) => {
      body = r.request().postDataJSON();
      return r.fulfill(json({ id: "sp2", qr_string: "00020101", amount: 9583, status: "pending", expires_at: new Date(Date.now() + 15 * 60_000).toISOString() }));
    });
    await page.goto("/bagian/tok2");
    await expect(page.getByRole("heading", { name: "Bayar bagian Anda" })).toBeVisible();
    await expect(page.getByText("Rp 9.583")).toBeVisible();
    await page.getByRole("button", { name: "Bayar dengan QRIS" }).click();
    await expect(page.getByText("Menunggu pembayaran")).toBeVisible();
    expect(typeof (body as { idempotency_key?: unknown }).idempotency_key).toBe("string");
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);

    status = "paid";
    await expect(page.getByRole("heading", { name: "Bagian Anda sudah lunas" })).toBeVisible({ timeout: 8000 });
  });

  test("tautan bagian yang salah memberi arahan", async ({ page }) => {
    await page.route("**/api/v1/public/split-shares/nope", (r) => r.fulfill(json({ code: "NOT_FOUND", error: "x" }, 404)));
    await page.goto("/bagian/nope");
    await expect(page.getByRole("heading", { name: "Tautan bagian tidak berlaku" })).toBeVisible();
  });
});

test("gerai tutup tidak membolehkan tambah ke keranjang dari modal detail produk", async ({ page }) => {
  await mockStore(page, { ordering_open: false, closed_reason: "store_closed" });
  await page.goto("/order/T1");
  await page.getByRole("button", { name: "Detail Croissant" }).click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await expect(page.getByText("Pemesanan sedang ditutup.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Masukkan keranjang" })).toHaveCount(0);
});

test("drawer Pesanan Saya menampilkan riwayat sesi dan membuka pesanan aktif", async ({ page }) => {
  await mockStore(page);
  const now = new Date().toISOString();
  await page.route("**/api/v1/public/guest/orders", (r) =>
    r.request().method() === "GET"
      ? r.fulfill(
          json({
            orders: [
              { id: "o1", order_number: "A-014", queue_number: "14", status: "pending_payment", payment_status: "unpaid", total_amount: 28750, created_at: now },
              { id: "o0", order_number: "A-010", queue_number: "10", status: "completed", payment_status: "paid", total_amount: 45000, created_at: now }
            ]
          })
        )
      : r.fulfill(json({ order: { id: "o1", order_number: "A-014" }, tracking_token: "trk" }, 201))
  );
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) =>
    r.fulfill(json({ payment: { id: "p1", qr_string: "00020101", amount: 28750, expires_at: new Date(Date.now() + 15 * 60_000).toISOString() } }, 201))
  );
  await page.route("**/api/v1/public/guest/ws-ticket", (r) => r.fulfill(json({}, 503)));
  await page.route("**/api/v1/public/orders/track/trk", (r) =>
    r.fulfill(json({ order_number: "A-014", status: "pending_payment", payment_status: "unpaid" }))
  );

  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByText("Menunggu pembayaran")).toBeVisible();
  await page.getByRole("button", { name: /Kembali ke menu/ }).click();

  await page.getByRole("button", { name: /Pesanan \(1\)/ }).click();
  const dialog = page.getByRole("dialog", { name: "Pesanan saya" });
  await expect(dialog).toBeVisible();
  await expect(dialog).toContainText("A-014");
  await expect(dialog).toContainText("A-010");
  await expect(dialog).toContainText("Rp 45.000");

  await dialog.getByRole("button", { name: "Lihat pesanan aktif" }).click();
  await expect(page.getByText("Menunggu pembayaran")).toBeVisible();
});

test("paket bundle memvalidasi semua slot dan mengirim bundle_items ke quote dan order", async ({ page }) => {
  await mockStore(page);
  const bundleCatalog = {
    ...CATALOG,
    products: [
      ...CATALOG.products,
      {
        id: "paket-pagi",
        category_id: "coffee",
        name: "Paket Pagi",
        available: true,
        variants: [{ id: "v-pkt", name: "Reguler", price: 50000, is_default: true, available: true }],
        modifier_groups: [],
        bundle_slots: [
          { id: "slot-drink", name: "Pilih Minuman", quantity: 1, display_order: 1, product_ids: ["latte"] },
          { id: "slot-food", name: "Pilih Roti", quantity: 1, display_order: 2, product_ids: ["croissant"] }
        ]
      }
    ]
  };
  let quoteBody: { items?: Array<{ product_id?: string; bundle_items?: unknown[] }> } = {};
  let orderBody: { items?: Array<{ product_id?: string; bundle_items?: unknown[] }> } = {};
  await page.route("**/api/v1/public/stores/senja/catalog", (r) => r.fulfill(json(bundleCatalog)));
  await page.route("**/api/v1/public/stores/senja/orders/quote", (r) => {
    quoteBody = r.request().postDataJSON();
    return r.fulfill(
      json({
        subtotal_amount: 50000,
        discount_amount: 0,
        service_charge_amount: 2500,
        tax_amount: 5000,
        total_amount: 57500,
        quote_fingerprint: "fp-pkt",
        lines: [{ product_name: "Paket Pagi", variant_name: "Reguler", quantity: 1, subtotal_amount: 50000 }]
      })
    );
  });
  await page.route("**/api/v1/public/guest/orders", (r) => {
    orderBody = r.request().postDataJSON();
    return r.fulfill(json({ order: { id: "o-pkt", order_number: "A-020" }, tracking_token: "trk-pkt" }, 201));
  });
  await page.route("**/api/v1/public/guest/orders/o-pkt/payments", (r) =>
    r.fulfill(json({ payment: { id: "p-pkt", qr_string: "00020101", amount: 57500 } }, 201))
  );
  await page.route("**/api/v1/public/guest/ws-ticket", (r) => r.fulfill(json({}, 503)));
  await page.route("**/api/v1/public/orders/track/trk-pkt", (r) =>
    r.fulfill(json({ order_number: "A-020", status: "pending_payment", payment_status: "unpaid" }))
  );

  await page.goto("/order/T1");
  await page.getByRole("button", { name: "Pilih Paket Pagi" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "Masukkan keranjang" }).click();
  await expect(dialog.getByText("Lengkapi pilihan")).toBeVisible();

  await dialog.getByLabel("Caffe Latte").check();
  await dialog.getByLabel(/Oat/).check();
  await dialog.getByLabel("Croissant").check();
  await dialog.getByRole("button", { name: "Masukkan keranjang" }).click();

  await page.getByRole("button", { name: /Lihat keranjang \(1 item\)/ }).click();
  await expect(page.getByRole("dialog")).toContainText("Rp 57.500");
  expect(quoteBody.items?.[0]?.product_id).toBe("paket-pagi");
  expect(quoteBody.items?.[0]?.bundle_items).toEqual([
    { slot_id: "slot-drink", product_id: "latte", variant_id: "v-l", modifiers: [{ option_id: "oat", quantity: 1, sub_addons: [] }] },
    { slot_id: "slot-food", product_id: "croissant", variant_id: "v-c", modifiers: [] }
  ]);

  await page.getByRole("button", { name: "Bayar Rp 57.500" }).click();
  await expect(page.getByText("Menunggu pembayaran")).toBeVisible();
  expect(orderBody.items?.[0]?.bundle_items).toEqual(quoteBody.items?.[0]?.bundle_items);
});

test("v4/v5 UX: bottom-sheet y>0 di 390x844, dialog terpusat di 1280x800, split per item, konfirmasi batal, dan anti-spam email .con", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await mockStore(page, { split_enabled: true });
  let cancelBody: unknown = null;
  let splitPayload: unknown = null;
  await page.route("**/api/v1/public/guest/orders", (r) => {
    if (r.request().method() === "GET") return r.fulfill(json({ orders: [] }));
    return r.fulfill(
      json(
        {
          order: {
            id: "o-v5",
            order_number: "A-050",
            items: [{ id: "oi-croissant", quantity: 2 }]
          },
          tracking_token: "trk-v5"
        },
        201
      )
    );
  });
  await page.route("**/api/v1/public/guest/orders/o-v5/splits", (r) => {
    if (r.request().method() === "POST") {
      splitPayload = r.request().postDataJSON();
      return r.fulfill(
        json(
          {
            links: [
              { split_number: 1, label: "Orang 1", amount: 14375, token: "tk-s1" },
              { split_number: 2, label: "Orang 2", amount: 14375, token: "tk-s2" }
            ]
          },
          201
        )
      );
    }
    return r.fulfill(json({ splits: [{ split_number: 1, status: "unpaid" }, { split_number: 2, status: "unpaid" }] }));
  });
  await page.route("**/api/v1/public/guest/orders/o-v5/cancel", (r) => {
    cancelBody = r.request().postDataJSON();
    return r.fulfill(json({ status: "cancelled" }));
  });
  await page.route("**/api/v1/public/guest/ws-ticket", (r) => r.fulfill(json({}, 503)));
  let trackedStatus = { status: "pending_payment", payment_status: "unpaid", order_number: "A-050" };
  await page.route("**/api/v1/public/orders/track/trk-v5", (r) => r.fulfill(json(trackedStatus)));

  await page.goto("/order/T1");
  await page.getByRole("button", { name: "Tambah Croissant" }).click();
  await page.getByRole("button", { name: "Tambah Croissant" }).click();
  await page.getByRole("button", { name: /Lihat keranjang/ }).click();

  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await expect(page.locator("[data-cart-bar]")).toHaveCount(0);
  const mobileBox = await dialog.boundingBox();
  expect(mobileBox).not.toBeNull();
  expect(mobileBox!.y).toBeGreaterThan(0);
  expect(Math.round(mobileBox!.y + mobileBox!.height)).toBeGreaterThanOrEqual(840);

  // Switch to 1280x800 tablet landscape and verify modal centers horizontally
  await page.setViewportSize({ width: 1280, height: 800 });
  const tabletBox = await dialog.boundingBox();
  expect(tabletBox).not.toBeNull();
  expect(tabletBox!.x).toBeGreaterThan(200);

  // Switch back to 390x844, pick Split Per item, and submit
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole("radio", { name: "Per item" }).click();
  await page.getByRole("button", { name: /Bagi tagihan/ }).click();

  await expect(page.getByRole("heading", { name: "Bagi tagihan" })).toBeVisible();
  expect(splitPayload).toEqual({
    strategy: "by_item",
    splits: [
      { label: "Orang 1", items: [{ order_item_id: "oi-croissant", quantity: 1 }] },
      { label: "Orang 2", items: [{ order_item_id: "oi-croissant", quantity: 1 }] }
    ]
  });

  // Self-cancel confirmation modal with reason chip
  await page.getByRole("button", { name: "Batalkan pesanan" }).click();
  await expect(page.getByRole("dialog")).toContainText("Batalkan pesanan ini?");
  await page.getByRole("button", { name: "Ingin ubah menu" }).click();
  await page.getByRole("button", { name: "Ya, batalkan pesanan" }).click();
  expect(cancelBody).toEqual({ reason: "Ingin ubah menu" });

  // Verify email .con typo suggestion + 60s cooldown on paid view
  trackedStatus = { status: "preparing", payment_status: "paid", order_number: "A-051" };
  await page.route("**/api/v1/public/guest/orders", (r) =>
    r.fulfill(json({ order: { id: "o-paid", order_number: "A-051" }, tracking_token: "trk-v5" }, 201))
  );
  await page.route("**/api/v1/public/guest/orders/o-paid/payments", (r) =>
    r.fulfill(json({ payment: { id: "p-paid", qr_string: "00020101", amount: 28750 } }, 201))
  );
  await page.route("**/api/v1/public/guest/orders/o-paid/receipt/send", (r) => r.fulfill(json({ ok: true })));

  await page.getByRole("button", { name: "Tambah Croissant" }).click();
  await page.getByRole("button", { name: /Lihat keranjang/ }).click();
  await page.getByRole("button", { name: /Bayar Rp/ }).click();
  await expect(page.getByRole("heading", { name: "Pembayaran diterima" })).toBeVisible();

  await page.getByLabel("Kirim struk ke email").fill("rani@gmail.con");
  await expect(page.getByText("rani@gmail.com")).toBeVisible();
  await page.getByRole("button", { name: "Gunakan" }).click();
  await page.getByRole("button", { name: "Kirim" }).click();
  await expect(page.getByText("Terkirim ke rani@gmail.com")).toBeVisible();
  await expect(page.getByRole("button", { name: /Kirim ulang \(\d+d\)/ })).toBeDisabled();
});

// PWA-02 (S4-Q7): after QUOTE_CHANGED the cart re-prices from the server and the retry carries the new fingerprint.
test("QUOTE_CHANGED memuat harga baru dari server dan bayar ulang memakai kuotasi baru", async ({ page }) => {
  await mockStore(page);
  let rejected = false;
  const fingerprints: unknown[] = [];
  await page.route("**/api/v1/public/stores/senja/orders/quote", (r) =>
    r.fulfill(json(rejected ? { ...QUOTE, subtotal_amount: 26100, service_charge_amount: 1305, tax_amount: 2595, total_amount: 30000, quote_fingerprint: "fp2" } : QUOTE))
  );
  await page.route("**/api/v1/public/guest/orders", (r) => {
    fingerprints.push(r.request().postDataJSON().expected_quote_fingerprint);
    if (!rejected) {
      rejected = true;
      return r.fulfill(json({ code: "QUOTE_CHANGED", error: "x" }, 409));
    }
    return r.fulfill(json({ order: { id: "o1", order_number: "A-014" }, tracking_token: "trk" }, 201));
  });
  await page.route("**/api/v1/public/guest/orders/o1/payments", (r) =>
    r.fulfill(json({ payment: { id: "p1", qr_string: "00020101", amount: 30000 } }, 201))
  );
  await addAndOpenCart(page);
  await page.getByRole("button", { name: "Bayar Rp 28.750" }).click();
  await expect(page.getByRole("dialog").getByRole("alert")).toContainText("Harga berubah");
  await page.getByRole("button", { name: "Bayar Rp 30.000" }).click();
  await expect.poll(() => fingerprints).toEqual(["fp", "fp2"]);
});
