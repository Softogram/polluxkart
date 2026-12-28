import 'server-only'
import { catalogApi, type Tag } from './api/catalog'
import { ApiError, unwrap } from './api/errors'
import { liveApi } from './api/live'
import type { components } from './api/schema'
import type { ShownProduct } from './product-page'
import type { Rating } from './review-words'

export type ReviewPage = components['schemas']['ReviewPage']

/**
 * What published reviews say about the products of a list, by the id of the product. A product without a published
 * review is not in it, and then nothing may show a star or a number for it.
 */
export type Ratings = ReadonlyMap<string, Rating>

/**
 * The newest published reviews of a product, and their sums: the same for everybody, so kept with the page of the
 * product under its tag. The API names that tag when a published review changes or goes, so nobody sees one that
 * is gone. Undefined when the API could not answer: the page opens anyway, and says so.
 */
export async function reviewsOf({ id, slug }: ShownProduct): Promise<ReviewPage | undefined> {
  return unlessUnanswered(
    catalogApi(`product:${slug}`).GET('/api/v1/reviews', { params: { query: { product: id } } }),
  )
}

/**
 * The stars for the cards of a list, in one question for all of them, up to the 100 that the API answers for (#396).
 * When the API could not answer, no card shows a star: a list is there to find products, and it opens anyway.
 *
 * @param isKept whether the list itself is kept for everybody. Its stars are then kept under the tag of each product
 *   in it, which the API names when a review of that product is published or goes. So every list that shows the
 *   product asks again, and no other one. The stars of a list that is not kept are asked anew, as the list is.
 */
export async function ratingsOf(
  products: Pick<components['schemas']['ProductListCard'], 'id' | 'slug'>[],
  { isKept }: { isKept: boolean },
): Promise<Ratings> {
  const [first, ...others] = products.map(({ slug }): Tag => `product:${slug}`)
  if (!first) return new Map()
  const answer = await unlessUnanswered(
    (isKept ? catalogApi(first, ...others) : liveApi).GET('/api/v1/reviews/summaries', {
      params: { query: { product: products.map(({ id }) => id) } },
    }),
  )
  return new Map(answer?.items.map(({ product, ...rating }) => [product, rating]))
}

/** Undefined when the API could not answer. */
async function unlessUnanswered<Data>(
  call: Parameters<typeof unwrap<Data>>[0],
): Promise<Data | undefined> {
  try {
    return await unwrap(call)
  } catch (error) {
    // Anything else is not about the API. Next.js, for example, throws to steer how a page is built.
    if (!(error instanceof ApiError)) throw error
    return undefined
  }
}
