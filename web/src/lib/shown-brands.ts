import 'server-only'
import { cache } from 'react'
import { catalogApi } from './api/catalog'
import { unwrap } from './api/errors'
import type { components } from './api/schema'

export type ShownBrand = components['schemas']['BrandView']

/** Every brand that has something on sale, from A to Z. */
export const shownBrands = cache(async (): Promise<ShownBrand[]> => {
  const { items } = await unwrap(catalogApi('home').GET('/api/v1/brands'))
  return items
})
