import type { Metadata } from "next";
import { HomeLanding } from "@/components/HomeLanding";
import { siteUrl } from "@/lib/site";

const title = "Cassy oleh AzureDevID: Kasir F&B dan QR Meja";
const description = "Kelola kasir dan dapur. Tamu bisa memindai QR meja untuk membuka menu, memesan, dan melihat status pesanan.";

export const metadata: Metadata = {
  title: { absolute: title },
  description,
  alternates: { canonical: "/" },
  openGraph: {
    type: "website",
    title,
    description,
    siteName: "Cassy oleh AzureDevID",
    images: [{ url: "/AndroidChrome512.png", width: 512, height: 512, alt: "Cassy oleh AzureDevID" }]
  },
  robots: { index: true, follow: true }
};

export default function HomePage() {
  const entities = [
    {
      "@context": "https://schema.org",
      "@type": "Organization",
      name: "AzureDevID",
      url: siteUrl,
      logo: new URL("/AndroidChrome512.png", siteUrl).toString()
    },
    {
      "@context": "https://schema.org",
      "@type": "SoftwareApplication",
      name: "Cassy",
      description,
      applicationCategory: "BusinessApplication",
      operatingSystem: "Android, Web"
    }
  ];
  return (
    <>
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(entities) }} />
      <HomeLanding />
    </>
  );
}
