import 'server-only'
import { cache } from 'react'
import { catalogApi } from './api/catalog'
import { ApiError, unwrap } from './api/errors'
import type { components } from './api/schema'

/** Who sells in this shop, as admins typed it in at /admin/tax-settings. */
export type ShownSeller = components['schemas']['SellerView']

/**
 * What every page says about the seller (#171), or null while admins have not typed all of it in. It is the
 * same for everybody, so one answer is kept for all visitors, and our API tells the website when it changes.
 * A page that fails without it would be worse than a page without it, so a problem only reaches the log.
 */
export const sellerIfAny = cache(async (): Promise<ShownSeller | null> => {
  try {
    const { seller } = await unwrap(catalogApi('seller').GET('/api/v1/seller'))
    return seller ?? null
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    console.error(error)
    return null
  }
})
