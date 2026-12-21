import type { Route } from 'next'
import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { pageOfProduct } from './product-page'

export type Cart = components['schemas']['CartView']
export type CartLine = components['schemas']['CartLine']

/** A cart holds at most this many of one version. The API says so too, and decides. */
export const MOST_OF_ONE = 10

export const EMPTY_CART: Cart = { lines: [], units: 0, subtotalPaise: 0 }

/** The page of the version in the line, so the shopper sees again what they chose. */
export const pageOfLine = ({ slug, options }: CartLine): Route =>
  pageOfProduct(
    slug,
    Object.entries(options).map(([key, value]) => `${key}:${value}`),
  )

/** "1 item" or "3 items". */
export const itemsIn = (units: number): string => (units === 1 ? '1 item' : `${units} items`)

/** Every answer is the whole cart, with every sum worked out by the server. */
export const addToCart = (sku: string, quantity = 1) =>
  unwrap(browserApi.POST('/api/v1/cart/items', { body: { sku, quantity } }))

export const changeQuantity = (sku: string, quantity: number) =>
  unwrap(
    browserApi.PATCH('/api/v1/cart/items/{sku}', {
      params: { path: { sku } },
      body: { quantity },
    }),
  )

export const removeFromCart = (sku: string) =>
  unwrap(browserApi.DELETE('/api/v1/cart/items/{sku}', { params: { path: { sku } } }))
