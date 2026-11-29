import type { Metadata } from "next";
import Link from "next/link";
import { CassyWordmark } from "@/components/CassyLogo";
import { siteUrl } from "@/lib/site";

export const metadata: Metadata = {
  title: { absolute: "Cassy oleh AzureDevID: Kasir POS, QR Meja, dan Omnichannel F&B" },
  description:
    "Platform kasir (POS) tablet Android, pemesanan QR meja tanpa aplikasi, KDS thermal 58/80mm, dan pencatatan GoFood, GrabFood, serta ShopeeFood dengan komisi platform Rp 0 (BYOK Midtrans).",
  alternates: { canonical: "/" },
  openGraph: {
    type: "website",
    title: "Cassy oleh AzureDevID: Kasir POS dan Pemesanan QR Meja F&B",
    description:
      "Sistem kasir F&B Indonesia dengan komisi platform 0% (BYOK Midtrans), pemesanan QR meja tanpa instal aplikasi, KDS dapur ESC/POS, dan struk digital.",
    siteName: "Cassy oleh AzureDevID",
    images: [{ url: "/AndroidChrome512.png", width: 512, height: 512, alt: "Cassy oleh AzureDevID" }]
  },
  twitter: {
    card: "summary",
    title: "Cassy: Kasir POS, QR Meja, dan Omnichannel F&B",
    description: "Platform kasir F&B Indonesia dengan BYOK Midtrans komisi 0% buatan AzureDevID."
  },
  robots: { index: true, follow: true }
};

const structuredData = [
  {
    "@context": "https://schema.org",
    "@type": "Organization",
    name: "AzureDevID",
    brand: "Cassy",
    url: siteUrl,
    logo: new URL("/AndroidChrome512.png", siteUrl).toString(),
    address: {
      "@type": "PostalAddress",
      addressLocality: "Jakarta",
      addressCountry: "ID"
    }
  },
  {
    "@context": "https://schema.org",
    "@type": "SoftwareApplication",
    name: "Cassy POS & Guest QR Ordering",
    applicationCategory: "BusinessApplication",
    operatingSystem: "Android, iOS, iPadOS, Web",
    inLanguage: ["id", "en"],
    offers: {
      "@type": "Offer",
      priceCurrency: "IDR",
      price: "0",
      description: "Halaman pemesanan QR meja gratis untuk tamu; langganan SaaS gerai F&B dengan komisi transaksi platform Rp 0."
    },
    description:
      "Aplikasi kasir POS tablet Android, pemesanan QR meja, layar antrean TV, dan pencatatan omnichannel kuliner Indonesia dengan kalkulasi harga terpusat di server dan kepatuhan UU PDP No. 27/2022."
  },
  {
    "@context": "https://schema.org",
    "@type": "FAQPage",
    mainEntity: [
      {
        "@type": "Question",
        name: "Apa keunggulan pembayaran BYOK Midtrans di Cassy?",
        acceptedAnswer: {
          "@type": "Answer",
          text: "Setiap gerai menghubungkan akun Midtrans miliknya sendiri secara terenkripsi. Dana QRIS Dinamis, GoPay, ShopeePay, dan Virtual Account cair langsung dari Midtrans ke rekening gerai dengan potongan komisi platform Cassy sebesar Rp 0."
        }
      },
      {
        "@type": "Question",
        name: "Bagaimana cara tamu memesan dan membayar di meja?",
        acceptedAnswer: {
          "@type": "Answer",
          text: "Tamu memindai kode QR meja dengan kamera ponsel, memilih menu di peramban tanpa instal aplikasi, lalu membayar via QRIS Dinamis, e-wallet, Virtual Account, atau tunai di kasir."
        }
      },
      {
        "@type": "Question",
        name: "Apakah Cassy mendukung pesanan GoFood, GrabFood, dan ShopeeFood?",
        acceptedAnswer: {
          "@type": "Answer",
          text: "Ya. Kasir dapat memilih kanal penjualan khusus dengan harga kanal dan perhitungan komisi otomatis tanpa mencampur saldo laci uang tunai, atau mengaktifkan webhook agregator opsional."
        }
      }
    ]
  }
];

const capabilities = [
  {
    title: "POS Tablet & Antrean Offline",
    body: "Kasir Android responsif dengan buka/tutup shift, split bill per tamu atau item, dan antrean kas offline saat internet terputus."
  },
  {
    title: "QR Meja Tanpa Instal Aplikasi",
    body: "Tamu memindai QR meja, memesan varian menu, memanggil pramusaji, dan mengunduh struk digital PDF resmi dari server."
  },
  {
    title: "KDS, Layar TV, & Printer 58/80mm",
    body: "Tiket dapur otomatis ke printer thermal LAN TCP 9100 atau Bluetooth SPP lengkap dengan pengalihan printer cadangan dan layar TV antrean."
  },
  {
    title: "Omnichannel & Rekonsiliasi Kurir",
    body: "Harga khusus GoFood, GrabFood, dan ShopeeFood tercatat rapi dengan kode order kurir, pengingat segel kemasan, dan buku kas terpisah."
  }
];

export default function HomePage() {
  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-6 px-5 py-6 text-ink">
      <script
        type="application/ld+json"
        dangerouslySetInnerHTML={{ __html: JSON.stringify(structuredData) }}
      />

      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-subtle pb-4">
        <CassyWordmark height={24} />
        <nav aria-label="Navigasi utama" className="flex flex-wrap items-center gap-2 text-sm">
          <Link
            href="/antrean"
            className="inline-flex min-h-[48px] items-center rounded-xl border border-subtle bg-surface px-3.5 font-semibold text-ink transition hover:border-brand"
          >
            Layar Antrean TV
          </Link>
          <Link
            href="/legal"
            className="inline-flex min-h-[48px] items-center rounded-xl border border-subtle bg-surface px-3.5 font-semibold text-ink transition hover:border-brand"
          >
            Privasi Tamu
          </Link>
          <Link
            href="/legal/mitra"
            className="inline-flex min-h-[48px] items-center rounded-xl bg-cassy px-3.5 font-semibold text-cassy-fg transition hover:opacity-95"
          >
            Untuk Mitra Gerai
          </Link>
        </nav>
      </header>

      <section className="space-y-4">
        <div className="flex flex-wrap gap-2 text-xs font-semibold text-subink">
          <span className="rounded-full border border-subtle bg-surface px-3 py-1 text-ink">
            Komisi Platform Rp 0 (BYOK Midtrans)
          </span>
          <span className="rounded-full border border-subtle bg-surface px-3 py-1 text-ink">
            Harga Otoritatif Server
          </span>
          <span className="rounded-full border border-subtle bg-surface px-3 py-1 text-ink">
            Patuh UU PDP No. 27/2022
          </span>
        </div>

        <h1 className="text-2xl font-bold tracking-tight text-ink sm:text-4xl">
          Kasir POS, pemesanan QR meja, dan dapur gerai dalam satu sistem utuh.
        </h1>

        <p className="text-sm leading-relaxed text-subink sm:text-base">
          <strong>Cassy</strong> oleh AzureDevID dirancang untuk kafe, restoran, kedai kopi, bakery, dan cloud kitchen
          di Indonesia. Seluruh perhitungan harga, pajak PB1, biaya layanan, dan stok divalidasi di server agar buku
          besar gerai akurat setiap shift.
        </p>

        <div className="flex flex-wrap gap-3 pt-1">
          <Link
            href="/legal/mitra"
            className="inline-flex min-h-[48px] items-center justify-center rounded-xl bg-cassy px-5 text-sm font-semibold text-cassy-fg transition hover:opacity-95"
          >
            Pelajari Kemitraan Gerai
          </Link>
          <Link
            href="/legal"
            className="inline-flex min-h-[48px] items-center justify-center rounded-xl border border-subtle bg-surface px-5 text-sm font-semibold text-ink transition hover:border-brand"
          >
            Keamanan &amp; Hak Data Tamu
          </Link>
        </div>
      </section>

      <section
        aria-label="Keunggulan biaya transaksi"
        className="rounded-2xl border border-subtle bg-surface p-4 sm:p-5"
      >
        <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <div className="space-y-1">
            <h2 className="text-base font-bold text-ink">
              Dana cair langsung ke rekening gerai, bukan ditahan perantara
            </h2>
            <p className="text-xs leading-relaxed text-subink sm:text-sm">
              Dengan skema Bring Your Own Key (BYOK) Midtrans, pembayaran QRIS Dinamis, GoPay, ShopeePay, dan Virtual
              Account diproses langsung ke akun merchant resmi milik gerai Anda tanpa biaya tambahan per transaksi dari
              Cassy.
            </p>
          </div>
          <div className="shrink-0 rounded-xl border border-subtle px-3.5 py-2 text-left sm:text-right">
            <div className="text-xs font-medium text-subink">Potongan Platform Cassy</div>
            <div className="text-xl font-bold text-ink">Rp 0 / transaksi</div>
          </div>
        </div>
      </section>

      <section aria-label="Kapabilitas utama Cassy" className="space-y-3">
        <h2 className="text-base font-bold text-ink sm:text-lg">Empat pilar operasional gerai F&amp;B</h2>
        <div className="grid gap-3 sm:grid-cols-2">
          {capabilities.map((item) => (
            <article key={item.title} className="rounded-xl border border-subtle bg-surface p-4">
              <h3 className="text-sm font-semibold text-ink">{item.title}</h3>
              <p className="mt-1.5 text-xs leading-relaxed text-subink sm:text-sm">{item.body}</p>
            </article>
          ))}
        </div>
      </section>

      <section aria-label="Cara memesan bagi tamu meja" className="space-y-3">
        <h2 className="text-base font-bold text-ink sm:text-lg">Alur tamu meja dalam 3 langkah</h2>
        <div className="grid gap-3 sm:grid-cols-3">
          <article className="rounded-xl border border-subtle bg-surface p-3.5">
            <h3 className="text-sm font-semibold text-ink">1. Pindai QR Meja</h3>
            <p className="mt-1 text-xs leading-relaxed text-subink">
              Arahkan kamera ponsel ke stiker QR meja gerai untuk membuka katalog menu secara instan.
            </p>
          </article>
          <article className="rounded-xl border border-subtle bg-surface p-3.5">
            <h3 className="text-sm font-semibold text-ink">2. Kuotasi Resmi Server</h3>
            <p className="mt-1 text-xs leading-relaxed text-subink">
              Pilih item dan varian; server menghitung subtotal, pajak, dan ketersediaan stok secara real-time.
            </p>
          </article>
          <article className="rounded-xl border border-subtle bg-surface p-3.5">
            <h3 className="text-sm font-semibold text-ink">3. Bayar &amp; Simpan Struk</h3>
            <p className="mt-1 text-xs leading-relaxed text-subink">
              Selesaikan pembayaran QRIS atau kasir, pantau status dapur, dan unduh struk PDF kapan saja.
            </p>
          </article>
        </div>
      </section>
    </div>
  );
}
