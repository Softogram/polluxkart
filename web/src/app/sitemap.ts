import type { MetadataRoute, Route } from 'next'
import { connection } from 'next/server'
import { pageOf } from '@/lib/api/product-list'
import { pageOfProduct } from '@/lib/product-page'
import { shownBrands } from '@/lib/shown-brands'
import { shownCategories } from '@/lib/shown-categories'
import { allProductSlugs } from '@/lib/shown-product'

/** Pages that are there whatever the shop sells. Each new one that search engines should list joins them. */
const PAGES: Route[] = ['/', '/about']

/** Search engines take no longer list in one file. */
const MOST = 50_000

/**
 * Every page that search engines should list. What our API said is kept like everywhere else, so nobody can
 * keep the database busy with it. When the API does not answer, there is no list: search engines then come
 * again, but half a list would say that the other products are gone.
 */
export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  await connection()
  const categories = await shownCategories()
  const brands = await shownBrands()
  const products = await allProductSlugs()
  const pages = [
    ...PAGES,
    ...categories.flatMap(({ slug, inside }) =>
      [slug, ...inside.map((one) => one.slug)].map((category) => pageOf({ category })),
    ),
    ...brands.map(({ slug }) => pageOf({ brand: slug })),
    ...products.map((slug) => pageOfProduct(slug)),
  ]
  if (pages.length > MOST * 0.8) {
    console.error(
      `sitemap.xml has ${pages.length} addresses, and ${MOST} fit. Split it with generateSitemaps.`,
    )
  }
  return pages
    .slice(0, MOST)
    .map((page) => ({ url: new URL(page, process.env.SITE_PUBLIC_URL).href }))
}
