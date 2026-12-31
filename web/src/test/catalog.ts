import type { SpecField } from '@/lib/category'
import type { Product } from '@/lib/product'
import { standInApi } from './api'

/*
 * One product of the admin's catalog, Galaxy A56 of Samsung in Phones, and the API that answers about it, for the
 * tests of the pages of products, versions and stock (#426).
 */

/** What can be known about each product of Phones: not a choice of versions. */
export const BATTERY: SpecField = {
  id: 'f1',
  version: 0,
  key: 'battery',
  kind: 'NUMBER',
  label: 'Battery',
  group: 'Power',
  unit: 'mAh',
  choices: [],
  filterable: true,
  comparable: true,
  variant: false,
}
export const PICTURE = {
  picture: 'pic1',
  alt: 'The front of the phone',
  files: [{ address: 'https://media.shop.test/pic1-480.webp', width: 480, height: 480 }],
}
export const BLACK = {
  id: 's1',
  code: 'A56-BLK',
  active: true,
  mrpPaise: 3_499_900,
  pricePaise: 3_199_900,
  options: {},
}
export const DRAFT: Product = {
  id: 'p1',
  slug: 'samsung-galaxy-a56',
  status: 'DRAFT',
  version: 7,
  wasShown: false,
  missing: [],
  name: 'Galaxy A56',
  category: 'c1',
  brand: 'b1',
  modelNumber: 'SM-A566',
  description: null,
  warrantyMonths: 12,
  hsnCode: '85171300',
  gstRateBps: 1800,
  countryOfOrigin: 'CN',
  maker: 'Acme, Pune',
  pieces: 2,
  specifications: [{ field: 'f1', number: 5000 }],
  skus: [BLACK],
  pictures: [PICTURE],
}

export function shopWith(product: Product, { fields = [BATTERY], onHand = 0, reserved = 0 } = {}) {
  const api = standInApi()
  api.answers('get', '/api/v1/admin/catalog/products/{id}', product)
  api.answers('get', '/api/v1/admin/catalog/categories/{id}', {
    category: {
      id: 'c1',
      version: 0,
      slug: 'phones',
      name: 'Phones',
      parent: null,
      hsnCode: '85171300',
      gstRateBps: 1800,
    },
    fields,
    look: { icon: null, picture: null },
  })
  api.answers('get', '/api/v1/admin/catalog/categories', { items: [] })
  api.answers('get', '/api/v1/admin/catalog/brands', {
    items: [{ id: 'b1', version: 0, slug: 'samsung', name: 'Samsung' }],
  })
  api.answers('get', '/api/v1/admin/inventory/stock', {
    items: product.skus.map(({ id }) => ({
      sku: id,
      onHand,
      reserved,
      available: onHand - reserved,
    })),
  })
  api.answers('get', '/api/v1/admin/inventory/low-stock-limit', { units: 3, version: 0 })
  return api
}

/** No history yet. */
export function withoutHistory(api: ReturnType<typeof standInApi>) {
  api.answers('get', '/api/v1/admin/inventory/stock/{sku}/movements', {
    items: [],
    nextCursor: null,
  })
  return api
}
