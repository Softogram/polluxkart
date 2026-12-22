// @vitest-environment jsdom
import { act, cleanup, renderHook } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { BLACK, CASE, cartOf } from '@/test/cart'
import { holdBack } from '@/test/held'
import { ApiError } from './api/errors'
import { addToCart, changeQuantity, removeFromCart, seePrice } from './cart'
import { askForCart, cartOfPage, forgetCart, useKnownCart } from './known-cart'

afterEach(() => {
  cleanup()
  forgetCart()
})

const CART = '/api/v1/cart'
const LINE = '/api/v1/cart/items/{sku}'

/** What every part of the page that shows the cart sees. */
const watch = () => renderHook(() => useKnownCart()).result

it('knows nothing before anything was asked', () => {
  expect(watch().current).toBeNull()
})

it('knows the answer of a read, which is one request', async () => {
  const api = standInApi()
  api.answers('get', CART, cartOf([BLACK], 2))
  const known = watch()

  await act(() => askForCart())

  expect(known.current?.cart.units).toBe(2)
  expect(api.calls).toEqual(['GET /api/v1/cart'])
})

it('keeps the answer of a change, when a read that left before it comes back after it', async () => {
  const api = standInApi()
  api.answers('get', CART, cartOf([BLACK], 2))
  api.answers('patch', LINE, cartOf([{ ...BLACK, quantity: 3 }], 3))
  const read = holdBack('GET', CART)
  const known = watch()

  const reading = askForCart()
  await act(() => changeQuantity('v-black', 3))
  read.letGo()
  await act(() => reading)

  // The read brought 2, which was true before plus. Taken, the count would say 2 things for a cart of 3.
  expect(known.current?.cart.units).toBe(3)
})

it('keeps the second of two reads, when the first comes back last', async () => {
  const api = standInApi()
  let reads = 0
  api.answers('get', CART, () => cartOf([BLACK], ++reads))
  const first = holdBack('GET', CART)
  const known = watch()

  const late = askForCart()
  await act(() => askForCart())
  first.letGo()
  await act(() => late)

  // The second read left last, and the stand-in answered it first, with 1.
  expect(known.current?.cart.units).toBe(1)
  expect(reads).toBe(2)
})

it('takes the cart of the page over a read that left before the page started', async () => {
  const api = standInApi()
  api.answers('get', CART, cartOf([BLACK], 2))
  const read = holdBack('GET', CART)
  const known = watch()

  const reading = askForCart()
  act(() => cartOfPage(cartOf([CASE], 1)))
  read.letGo()
  await act(() => reading)

  expect(known.current?.cart.lines.map(({ sku }) => sku)).toEqual(['v-case'])
})

it('keeps what it knows when a read fails, and tells the one who asked', async () => {
  const api = standInApi()
  api.answers('get', CART, cartOf([BLACK], 2))
  const known = watch()
  await act(() => askForCart())

  api.refuses('get', CART, 'service_unavailable', 503)
  const failed = await askForCart().catch((error: unknown) => error)

  expect(failed).toBeInstanceOf(ApiError)
  expect((failed as ApiError).code).toBe('service_unavailable')
  expect(known.current?.cart.units).toBe(2)
})

type Api = ReturnType<typeof standInApi>
const FOUR = cartOf([BLACK], 4)

it.each([
  [
    'an add',
    (api: Api) => api.answers('post', '/api/v1/cart/items', FOUR),
    () => addToCart('v-black', 2999900),
  ],
  ['a change', (api: Api) => api.answers('patch', LINE, FOUR), () => changeQuantity('v-black', 4)],
  ['a removal', (api: Api) => api.answers('delete', LINE, FOUR), () => removeFromCart('v-black')],
  [
    '"OK"',
    (api: Api) => api.answers('put', '/api/v1/cart/items/{sku}/price-seen', FOUR),
    () => seePrice('v-black', 2999900),
  ],
])('knows the answer of %s, without a read', async (_, answers, send) => {
  const api = standInApi()
  answers(api)
  const known = watch()

  await act(() => send())

  expect(known.current?.cart.units).toBe(4)
  expect(api.calls.filter((call) => call.startsWith('GET /api/v1/cart'))).toEqual([])
})

it('tells every part that watches, and each sees the same answer', async () => {
  standInApi().answers('get', CART, cartOf([BLACK], 2))
  const [one, other] = [watch(), watch()]
  const told = vi.fn()
  renderHook(() => {
    told(useKnownCart())
  })

  await act(() => askForCart())

  expect(one.current).toBe(other.current)
  expect(told).toHaveBeenLastCalledWith(one.current)
})
