import 'server-only'
import { liveApi } from './api/live'
import { ApiError, unwrap } from './api/errors'
import type { ShownProduct, Version } from './product-page'

/**
 * Whether a shopper can buy each version now, by the id of the version. A version that is missing is one that
 * nobody could say anything about, and then nothing may claim that it is in stock.
 */
export type Stock = ReadonlyMap<string, boolean>

/** As many versions as the API answers for in one question. */
const AT_ONCE = 100

/**
 * Asked anew for every page, because it changes with every sale, and never kept with the catalog's answers.
 * All versions at once: one question for a product with up to a hundred of them. When the API cannot say, the
 * page still opens, and says so.
 */
export async function stockOf({ versions }: ShownProduct): Promise<Stock> {
  const ids = versions.map(({ id }) => id)
  const parts = Array.from({ length: Math.ceil(ids.length / AT_ONCE) }, (_, part) =>
    ids.slice(part * AT_ONCE, (part + 1) * AT_ONCE),
  )
  try {
    const answers = await Promise.all(
      parts.map((sku) =>
        unwrap(liveApi.GET('/api/v1/availability', { params: { query: { sku } } })),
      ),
    )
    return new Map(answers.flatMap(({ items }) => items.map(({ sku, inStock }) => [sku, inStock])))
  } catch (error) {
    // Anything else is not about the API. Next.js, for example, throws to steer how a page is built.
    if (!(error instanceof ApiError)) throw error
    return new Map()
  }
}

/** True or false, or undefined when nobody could say. */
export const isInStock = (stock: Stock, { id }: Pick<Version, 'id'>): boolean | undefined =>
  stock.get(id)
