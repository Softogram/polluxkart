import 'server-only'
import { cache } from 'react'
import { catalogApi } from './api/catalog'
import { ApiError, unwrap } from './api/errors'
import type { components } from './api/schema'

/** One at the top, with those that stand in it. */
export type ShownCategory = components['schemas']['CategoryView']

/**
 * Every category that has something on sale, from A to Z. Many parts of one page need them: the header, the
 * footer, the page itself, and the page "not found", which Next.js prepares along with it. They share one answer.
 */
export const shownCategories = cache(async (): Promise<ShownCategory[]> => {
  const { items } = await unwrap(catalogApi('home').GET('/api/v1/categories'))
  return items
})

/** The same for a menu: the rest of the page works without it, so it must not fail because of it. */
export const categoriesIfAny = cache(async (): Promise<ShownCategory[]> => {
  try {
    return await shownCategories()
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    console.error(error)
    return []
  }
})
