import { useSyncExternalStore } from 'react'
import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'

type Cart = components['schemas']['CartView']

/** An answer of the cart, and the number that its request got when it left. A later request knows more. */
export interface Known {
  cart: Cart
  asked: number
}

let known: Known | null = null
let asked = 0
const watchers = new Set<() => void>()

/**
 * What this browser knows of its cart: the answer of the request that left last, of those whose answers came. Every
 * answer is the whole cart, so it is all that the count, the drawer and the page of the cart show. Null until one came.
 */
export function useKnownCart(): Known | null {
  return useSyncExternalStore(
    watch,
    () => known,
    () => null,
  )
}

/** How many requests of the cart have left so far. Something that shows only what came after it started, asks. */
export const requestsSoFar = (): number => asked

/**
 * Sends one request of the cart, and makes its answer known everywhere. An answer that comes back after the answer of
 * a later request is dropped: a read that left before a press of plus would bring back the old quantity.
 */
export async function fromCart(send: () => Promise<Cart>): Promise<Cart> {
  const mine = ++asked
  const cart = await send()
  take({ cart, asked: mine })
  return cart
}

/** The cart that the server read for the page, newer than every request that left before the page started. */
export function cartOfPage(cart: Cart): void {
  take({ cart, asked: ++asked })
}

/**
 * Asks for the cart from the browser. Signed in, its answer also merges the cart of before sign-in and makes the
 * browser forget that cart's cookie, which a page built on the server cannot do (#126).
 */
export const askForCart = (): Promise<Cart> =>
  fromCart(() => unwrap(browserApi.GET('/api/v1/cart')))

/** Each test begins with it, because the browser keeps what it knows from one test to the next. */
export function forgetCart(): void {
  known = null
  watchers.forEach((tell) => tell())
}

function take(answer: Known) {
  if (known !== null && known.asked > answer.asked) return
  known = answer
  watchers.forEach((tell) => tell())
}

function watch(tell: () => void) {
  watchers.add(tell)
  return () => watchers.delete(tell)
}
