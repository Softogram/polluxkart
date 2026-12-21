// @vitest-environment jsdom
import { act, cleanup, render } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { EMPTY_CART } from '@/lib/cart'
import { askWhoIsHere } from '@/lib/visitor'
import { standInApi } from '@/test/api'
import { JoinCarts } from './JoinCarts'

const WHO = '/api/v1/auth/session'
const CART = 'GET /api/v1/cart'

afterEach(cleanup)

/** What the header learns about the visitor, as it asks on every page. */
async function visitorIs(signedIn: boolean | null, api = standInApi()) {
  if (signedIn === null) {
    api.refuses('get', WHO, 'service_unavailable', 503)
  } else {
    api.answers('get', WHO, { signedIn, name: null })
  }
  await act(() => askWhoIsHere())
  return api
}

it('asks for the cart once, as soon as somebody is signed in, and shows nothing', async () => {
  const api = await visitorIs(false)
  api.answers('get', '/api/v1/cart', EMPTY_CART)
  const { container } = render(<JoinCarts />)
  expect(api.calls).not.toContain(CART)

  await visitorIs(true, api)
  await visitorIs(true, api)

  await vi.waitFor(() => expect(api.calls.filter((call) => call === CART)).toHaveLength(1))
  expect(container.innerHTML).toBe('')
})

it('asks nothing for a stranger, nor while nobody knows', async () => {
  const api = await visitorIs(null)
  render(<JoinCarts />)
  await visitorIs(false, api)

  expect(api.calls).not.toContain(CART)
})

it.each([
  ['refuses', () => standInApi().refuses('get', '/api/v1/cart', 'service_unavailable', 503)],
  [
    'cannot be reached',
    () => vi.stubGlobal('fetch', () => Promise.reject(new TypeError('Failed to fetch'))),
  ],
])('says nothing when the API %s', async (_, failing) => {
  await visitorIs(true)
  const asked = vi.fn()
  failing()
  const fetch = globalThis.fetch
  vi.stubGlobal('fetch', async (request: Request) => {
    asked(new URL(request.url).pathname)
    return fetch(request)
  })
  const failed = vi.fn()
  window.addEventListener('unhandledrejection', failed)

  const { container } = render(<JoinCarts />)

  await vi.waitFor(() => expect(asked).toHaveBeenCalledWith('/api/v1/cart'))
  await new Promise((resolve) => setTimeout(resolve, 20))
  window.removeEventListener('unhandledrejection', failed)
  expect(failed).not.toHaveBeenCalled()
  expect(container.innerHTML).toBe('')
})
