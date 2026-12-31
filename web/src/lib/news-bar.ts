import 'server-only'
import { cache } from 'react'
import { catalogApi } from './api/catalog'
import { ApiError, unwrap } from './api/errors'

/**
 * The sentence in the bar above the header of every page (#438), or null while there is none. It is the same for
 * everybody, so one answer is kept for all visitors, and our API tells the website when it changes. A page that
 * fails without it would be worse than a page without it, so a problem only reaches the log.
 */
export const newsIfAny = cache(async (): Promise<string | null> => {
  try {
    const { sentence } = await unwrap(catalogApi('news-bar').GET('/api/v1/news-bar'))
    return sentence ?? null
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    console.error(error)
    return null
  }
})
