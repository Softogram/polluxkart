import 'server-only'
import { catalogApi } from './api/catalog'
import { ApiError, unwrap } from './api/errors'
import type { components } from './api/schema'
import type { ShownProduct } from './product-page'

export type ReviewPage = components['schemas']['ReviewPage']

/**
 * The newest published reviews of a product, and their sums: the same for everybody, so kept with the page of the
 * product under its tag. The API names that tag when a published review changes or goes, so nobody sees one that
 * is gone. Undefined when the API could not answer: the page opens anyway, and says so.
 */
export async function reviewsOf({ id, slug }: ShownProduct): Promise<ReviewPage | undefined> {
  try {
    return await unwrap(
      catalogApi(`product:${slug}`).GET('/api/v1/reviews', { params: { query: { product: id } } }),
    )
  } catch (error) {
    // Anything else is not about the API. Next.js, for example, throws to steer how a page is built.
    if (!(error instanceof ApiError)) throw error
    return undefined
  }
}
