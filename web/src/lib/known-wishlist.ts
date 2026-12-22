import { useEffect, useSyncExternalStore } from 'react'
import { browserApi } from './api/browser'
import { ApiError, unwrap } from './api/errors'
import { explain } from './api/explain'
import type { components } from './api/schema'
import { useVisitor } from './visitor'

export type Wishlist = components['schemas']['WishlistView']
export type Wish = components['schemas']['WishlistItem']

/** What came back for a product that the tab kept while its shopper signed in. */
export interface AfterSignIn {
  product: string
  saved: boolean
  text: string
}

interface Known {
  wishlist: Wishlist | null
  asked: number
  afterSignIn: AfterSignIn | null
}

const NOTHING: Known = { wishlist: null, asked: 0, afterSignIn: null }

let known: Known = NOTHING
let asked = 0
/** The answer about the visitor that the page last asked the wishlist for. A new one asks again. */
let askedFor: object | null = null
const watchers = new Set<() => void>()

/** The product waits here while its shopper signs in. It belongs to the tab, and ends with it. */
const KEPT = 'polluxkart.wish-after-sign-in'
/** How long it waits, in milliseconds: a shopper who signs in later has forgotten pressing the heart. */
const KEPT_FOR = 30 * 60 * 1000

/**
 * What this browser knows of its wishlist: the answer of the request that left last, of those whose answers came.
 * Every answer is the whole wishlist, so every heart of the page and the page of the wishlist show it. Null until one
 * came, also for a stranger, who has none.
 */
export function useKnownWishlist(): Known {
  return useSyncExternalStore(
    watch,
    () => known,
    () => NOTHING,
  )
}

/**
 * The wishlist that the hearts of a page show. Once somebody is known to be signed in, the page asks for it once,
 * whichever heart comes first. A tab that kept a product while its shopper signed in saves it with that request, and
 * the answer is the wishlist too.
 */
export function useWishlistOfThisPage(): Known {
  const visitor = useVisitor()
  useEffect(() => {
    if (!visitor?.signedIn || visitor === askedFor) return
    // A new answer about the visitor comes after a sign-in, and when the back button brings a page back as it was.
    askedFor = visitor
    void firstAsk()
  }, [visitor])
  return useKnownWishlist()
}

/** How many requests of the wishlist have left so far. Something that shows only what came after it started, asks. */
export const requestsSoFar = (): number => asked

/**
 * Sends one request of the wishlist, and makes its answer known everywhere. An answer that comes back after the
 * answer of a later request is dropped: a read that left before a press would bring back the heart of before.
 */
export async function fromWishlist(send: () => Promise<Wishlist>): Promise<Wishlist> {
  const mine = ++asked
  const wishlist = await send()
  take({ ...known, wishlist, asked: mine })
  return wishlist
}

/** The wishlist that the server read for the page, newer than every request that left before the page started. */
export function wishlistOfPage(wishlist: Wishlist): void {
  take({ ...known, wishlist, asked: ++asked })
}

export const askForWishlist = (): Promise<Wishlist> =>
  fromWishlist(() => unwrap(browserApi.GET('/api/v1/wishlist')))

export const addToWishlist = (product: string): Promise<Wishlist> =>
  fromWishlist(() => unwrap(browserApi.POST('/api/v1/wishlist/items', { body: { product } })))

export const removeFromWishlist = (product: string): Promise<Wishlist> =>
  fromWishlist(() =>
    unwrap(
      browserApi.DELETE('/api/v1/wishlist/items/{product}', { params: { path: { product } } }),
    ),
  )

/** Whether the product is in the wishlist. */
export const isWished = (wishlist: Wishlist | null, product: string): boolean =>
  wishlist?.items.some((wish) => wish.product === product) ?? false

/** Keeps the product in this tab, to save it once its shopper is signed in. */
export function keepForAfterSignIn(product: string): void {
  try {
    sessionStorage.setItem(KEPT, JSON.stringify({ product, until: Date.now() + KEPT_FOR }))
  } catch {
    // A browser that keeps nothing: the shopper presses the heart again after signing in.
  }
}

/** Each test begins with it, because the browser keeps what it knows from one test to the next. */
export function forgetWishlist(): void {
  known = NOTHING
  askedFor = null
  watchers.forEach((tell) => tell())
}

/** The first request of a page: the add of a kept product, or a read. */
async function firstAsk(): Promise<void> {
  const product = takeKept()
  if (product !== null) {
    try {
      await addToWishlist(product)
      tellAfterSignIn({ product, saved: true, text: 'Saved to your wishlist.' })
      return
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      tellAfterSignIn({ product, saved: false, text: explain(error) })
    }
  }
  // A failure loses nothing: every heart stays empty and works, and its press brings the truth.
  await askForWishlist().catch(() => {})
}

/** The kept product, once: a second page of the tab does not save it again. Null when none waits, or it waited too long. */
function takeKept(): string | null {
  try {
    const text = sessionStorage.getItem(KEPT)
    sessionStorage.removeItem(KEPT)
    if (text === null) return null
    const { product, until } = JSON.parse(text) as { product?: unknown; until?: unknown }
    return typeof product === 'string' && typeof until === 'number' && Date.now() < until
      ? product
      : null
  } catch {
    return null
  }
}

function tellAfterSignIn(afterSignIn: AfterSignIn) {
  known = { ...known, afterSignIn }
  watchers.forEach((tell) => tell())
}

function take(answer: Known) {
  if (known.wishlist !== null && known.asked > answer.asked) return
  known = answer
  watchers.forEach((tell) => tell())
}

function watch(tell: () => void) {
  watchers.add(tell)
  return () => watchers.delete(tell)
}
