import type { MetadataRoute, Route } from 'next'
import { connection } from 'next/server'

/** Every page that search engines should list. Products, categories and brands join with #117. */
const PAGES: Route[] = ['/', '/about']

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  await connection()
  return PAGES.map((page) => ({ url: new URL(page, process.env.SITE_PUBLIC_URL).href }))
}
