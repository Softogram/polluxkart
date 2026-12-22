import type { Route } from 'next'
import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { formatPaise } from './format'
import { fromCart } from './known-cart'
import { pageOfProduct } from './product-page'

export type Cart = components['schemas']['CartView']
export type CartLine = components['schemas']['CartLine']

/** A cart holds at most this many of one version. The API says so too, and decides. */
export const MOST_OF_ONE = 10

/** A cart holds at most this many different versions, also after a guest cart joined it. */
export const MOST_LINES = 50

export const EMPTY_CART: Cart = { lines: [], units: 0, subtotalPaise: 0, leftOut: 0 }

/**
 * What it did to a line that the cart from before sign-in joined, in words, until the shopper changes the line. Null
 * for a line that only one cart held.
 */
export function mergeNote({ quantity, mergedQuantity }: CartLine): string | null {
  if (mergedQuantity == null) return null
  return mergedQuantity > quantity
    ? `This was also in your cart from before you signed in. Together that made ${mergedQuantity}, and a cart holds at most ${MOST_OF_ONE} of one version.`
    : 'This was also in your cart from before you signed in, so we added the two together.'
}

/** How many versions did not fit when the cart from before sign-in joined, in words, or null for none. */
export function leftOutNote(leftOut: number): string | null {
  if (leftOut < 1) return null
  const things = leftOut === 1 ? '1 older thing' : `${leftOut} older things`
  return `${things} did not fit, because a cart holds at most ${MOST_LINES} different things.`
}

/**
 * What the line says of its price, when today's is another than the one that the shopper chose it at. Both prices
 * come from the API, and nothing here compares them. Null when the price is the same, or the line is not on sale.
 */
export function priceNote({ priceChange, priceSeenPaise, pricePaise }: CartLine): string | null {
  if (priceChange == null || priceSeenPaise == null || pricePaise == null) return null
  const way = priceChange === 'UP' ? 'up' : 'down'
  return `The price went ${way} from ${formatPaise(priceSeenPaise)} to ${formatPaise(pricePaise)} since you chose it.`
}

/**
 * Whether the line can be ordered as it is, in words that never say how many units there are. Null when it can, when
 * nobody could check, and for a line that is not on sale, which says "No longer sold" instead.
 */
export function stockNote({ stock, quantity }: CartLine): string | null {
  switch (stock) {
    case 'OUT_OF_STOCK':
      return 'Out of stock just now. It cannot be ordered until it is back.'
    case 'SHORT_OF_STOCK':
      return `We do not have ${quantity} of this in stock just now. Choose fewer, or remove it.`
    default:
      return null
  }
}

/** Whether something about the line changed since the shopper chose it: its price, its stock, or its sale. */
const hasChanged = (line: CartLine): boolean =>
  !line.onSale || priceNote(line) != null || stockNote(line) != null

/**
 * Above the lines: how many of them changed since the shopper chose them, so a line at the bottom is not missed.
 * Null when none did.
 */
export function changedNote({ lines }: Cart): string | null {
  const changed = lines.filter(hasChanged).length
  if (changed === 0) return null
  return changed === 1
    ? '1 thing in your cart has changed since you chose it. Its line says how.'
    : `${changed} things in your cart have changed since you chose them. Their lines say how.`
}

/** Above the lines, when inventory did not answer: the cart then says nothing about stock, never "in stock". */
export function uncheckedNote({ lines }: Cart): string | null {
  return lines.some((line) => line.stock === 'NOT_CHECKED')
    ? 'We could not check the stock just now, so your cart does not say what is out of stock. Open it again in a moment.'
    : null
}

/**
 * What an answer brings that the page did not show before, for a screen reader: each new notice of a line, with
 * its name, and the sentence about stock that nobody could check. A notice that was there already is not read again.
 */
export function newNotices(before: Cart, after: Cart): string[] {
  const said = (cart: Cart) => [
    ...cart.lines.flatMap((line) =>
      [priceNote(line), stockNote(line)]
        .filter((note) => note != null)
        .map((note) => `${line.name}: ${note}`),
    ),
    ...[uncheckedNote(cart)].filter((note) => note != null),
  ]
  const old = new Set(said(before))
  return said(after).filter((note) => !old.has(note))
}

/** The page of the version in the line, so the shopper sees again what they chose. */
export const pageOfLine = ({ slug, options }: Pick<CartLine, 'slug' | 'options'>): Route =>
  pageOfProduct(
    slug,
    Object.entries(options).map(([key, value]) => `${key}:${value}`),
  )

/*
 * Every answer is the whole cart, with every sum worked out by the server. Each goes through fromCart, so the count in
 * the header, the drawer and the page of the cart show it without asking again.
 */

/** The price that the page showed beside the button lets the cart say later when it changed. It is never charged. */
export const addToCart = (sku: string, priceSeenPaise: number, quantity = 1) =>
  fromCart(() =>
    unwrap(browserApi.POST('/api/v1/cart/items', { body: { sku, quantity, priceSeenPaise } })),
  )

/** "OK" on a notice of a new price: the line stays at the price that the page showed on it, and the notice goes. */
export const seePrice = (sku: string, priceSeenPaise: number) =>
  fromCart(() =>
    unwrap(
      browserApi.PUT('/api/v1/cart/items/{sku}/price-seen', {
        params: { path: { sku } },
        body: { priceSeenPaise },
      }),
    ),
  )

export const changeQuantity = (sku: string, quantity: number) =>
  fromCart(() =>
    unwrap(
      browserApi.PATCH('/api/v1/cart/items/{sku}', {
        params: { path: { sku } },
        body: { quantity },
      }),
    ),
  )

export const removeFromCart = (sku: string) =>
  fromCart(() =>
    unwrap(browserApi.DELETE('/api/v1/cart/items/{sku}', { params: { path: { sku } } })),
  )
