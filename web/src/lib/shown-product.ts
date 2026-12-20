import 'server-only'
import { notFound } from 'next/navigation'
import { cache } from 'react'
import { catalogApi, isTag } from './api/catalog'
import { ApiError, unwrap } from './api/errors'
import type { ShownProduct } from './product-page'

/**
 * The last part of the web address of every product on sale. One part after another, so that a large shop
 * never sends us all of them at once. Every change in the shop reports "home".
 */
export async function allProductSlugs(): Promise<string[]> {
  const slugs: string[] = []
  let cursor: string | undefined
  do {
    const part = await unwrap(
      catalogApi('home').GET('/api/v1/product-addresses', { params: { query: { cursor } } }),
    )
    slugs.push(...part.items)
    cursor = part.nextCursor ?? undefined
  } while (cursor !== undefined)
  return slugs
}

/**
 * A product with all its versions, so one kept answer is enough, whichever version somebody looks at. Its
 * title and its page need it, and share it. What is not on sale is not found.
 */
export const shownProduct = cache(async (slug: string): Promise<ShownProduct> => {
  const tag = `product:${slug}` as const
  // No product can have this address, so there is nothing to ask.
  if (!isTag(tag)) notFound()
  try {
    return await unwrap(
      catalogApi('products', tag).GET('/api/v1/products/{slug}', { params: { path: { slug } } }),
    )
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) notFound()
    throw error
  }
})
