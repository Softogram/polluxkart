// @vitest-environment jsdom
import { act, cleanup, renderHook } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { A56, CASE, wishlistOf } from '@/test/wishlist'
import {
  addToWishlist,
  askForWishlist,
  forgetWishlist,
  isWished,
  useKnownWishlist,
  useWishlistOfThisPage,
  wishlistOfPage,
} from './known-wishlist'
import { askWhoIsHere } from './visitor'

const SESSION = '/api/v1/auth/session'
const WISHLIST = '/api/v1/wishlist'
const ITEMS = '/api/v1/wishlist/items'

beforeEach(() => {
  forgetWishlist()
  sessionStorage.clear()
})
afterEach(cleanup)

it('drops an answer that comes back after the answer of a later request', async () => {
  const api = standInApi()
  let answer!: () => void
  const came = new Promise<void>((resolve) => (answer = resolve))
  api.answers('get', WISHLIST, wishlistOf([]))
  api.answers('post', ITEMS, wishlistOf([A56]))
  const real = globalThis.fetch
  vi.stubGlobal('fetch', async (request: Request) => {
    // The read left first, and comes back last, with the wishlist of before the press.
    if (request.method === 'GET' && request.url.endsWith(WISHLIST)) await came
    return real(request)
  })
  const { result } = renderHook(useKnownWishlist)

  const read = askForWishlist()
  await act(() => addToWishlist(A56.product))
  answer()
  await act(() => read)

  expect(result.current.wishlist).toEqual(wishlistOf([A56]))
})

it('takes the wishlist of a page as newer than every request that left before', async () => {
  const api = standInApi()
  api.answers('get', WISHLIST, wishlistOf([]))
  const { result } = renderHook(useKnownWishlist)
  let answer!: () => void
  const came = new Promise<void>((resolve) => (answer = resolve))
  const real = globalThis.fetch
  vi.stubGlobal('fetch', async (request: Request) => {
    await came
    return real(request)
  })

  const read = askForWishlist()
  act(() => wishlistOfPage(wishlistOf([CASE])))
  answer()
  await act(() => read)

  expect(result.current.wishlist).toEqual(wishlistOf([CASE]))
})

it('asks again with each new answer about the visitor, as after the back button', async () => {
  const api = standInApi()
  api.answers('get', SESSION, { signedIn: true, name: 'Priya' })
  api.answers('get', WISHLIST, wishlistOf([A56]))
  await act(() => askWhoIsHere())
  renderHook(useWishlistOfThisPage)
  renderHook(useWishlistOfThisPage)
  await vi.waitFor(() =>
    expect(api.calls.filter((call) => call === `GET ${WISHLIST}`)).toHaveLength(1),
  )

  await act(() => askWhoIsHere())

  await vi.waitFor(() =>
    expect(api.calls.filter((call) => call === `GET ${WISHLIST}`)).toHaveLength(2),
  )
})

it('asks nothing for a stranger', async () => {
  const api = standInApi()
  api.answers('get', SESSION, { signedIn: false, name: null })
  await act(() => askWhoIsHere())

  const { result } = renderHook(useWishlistOfThisPage)

  expect(result.current.wishlist).toBeNull()
  expect(api.calls).toEqual([`GET ${SESSION}`])
})

it('knows which products are in it, and that nothing is in a wishlist nobody knows', () => {
  expect(isWished(wishlistOf([A56]), A56.product)).toBe(true)
  expect(isWished(wishlistOf([A56]), CASE.product)).toBe(false)
  expect(isWished(null, A56.product)).toBe(false)
})
