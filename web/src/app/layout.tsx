import type { Metadata } from 'next'
import { connection } from 'next/server'
import { PREVIEW } from '@/lib/preview'
import { SHOP_NAME } from '@/lib/shop'
import { fonts } from '@/styles/fonts'
import '@/styles/globals.css'

/** For search engines and link previews. Each page adds its own title and description. */
export async function generateMetadata(): Promise<Metadata> {
  await connection()
  return {
    metadataBase: new URL(process.env.SITE_PUBLIC_URL!),
    title: {
      default: `${SHOP_NAME} | Electronics online in India`,
      template: `%s | ${SHOP_NAME}`,
    },
    description: `${SHOP_NAME} is an electronics shop run by a family business in India. Every order comes with a GST invoice.`,
    // "This page without anything that was added to its address", so copies count as one page.
    alternates: { canonical: './' },
    openGraph: PREVIEW,
  }
}

export default async function RootLayout({ children }: { children: React.ReactNode }) {
  // Build every page when somebody asks for it. What the API said about the catalog is kept, see
  // catalogApi, so this is fast, and building the website needs no API.
  await connection()

  return (
    // Behind an open panel or question, the page stays where it is. And what the keyboard or a link leads to
    // does not end up below the header, or below the bars at the bottom of the screen, whose height BottomBars
    // measures.
    <html
      lang="en-IN"
      className={`${fonts} has-[:modal]:overflow-hidden scroll-pb-(--bottom-bars) lg:scroll-pt-20`}
    >
      <body>{children}</body>
    </html>
  )
}
