import type { MetadataRoute } from 'next'
import { connection } from 'next/server'
import { SHOP_ADDRESS } from '@/lib/shop'

/**
 * For search engines. Pages that they should not list are not here, but carry a header that says so
 * (next.config.ts). If they were forbidden here, nobody would read that header.
 */
export default async function robots(): Promise<MetadataRoute.Robots> {
  await connection()
  const site = process.env.SITE_PUBLIC_URL

  // Staging and other copies would compete with the real shop.
  if (site !== SHOP_ADDRESS) return { rules: { userAgent: '*', disallow: '/' } }
  return { rules: { userAgent: '*', disallow: '/api/' }, sitemap: `${site}/sitemap.xml` }
}
