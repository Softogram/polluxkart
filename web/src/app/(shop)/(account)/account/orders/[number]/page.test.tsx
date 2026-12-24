// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { SHOWN } from '@/test/orders'
import OrderPage from './page'

const headers = vi.hoisted(() => ({ cookie: '__Host-pk_session=abc' }))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers(headers)) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (to: string) => {
    throw new Error(`goes to ${to}`)
  },
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

const at = (number: string) => ({
  params: Promise.resolve({ number }),
  searchParams: Promise.resolve({}),
})

/** The page as the server makes it, and drawn: PageFailed sends a visitor on only when it is drawn. */
const shown = async (number = SHOWN.number) => render(await OrderPage(at(number)))

// P8
it('reads the order of its address once on the server, with the cookie of the visitor', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/orders/{number}', SHOWN)
  const sent: Headers[] = []
  const real = globalThis.fetch
  vi.stubGlobal('fetch', (request: Request) => {
    sent.push(request.headers)
    return real(request)
  })

  await shown()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Order PK2612-00042')
  expect(api.calls).toEqual([`GET /api/v1/orders/${SHOWN.number}`])
  expect(sent[0]!.get('Cookie')).toBe('__Host-pk_session=abc')
  vi.unstubAllGlobals()
})

it('keeps a number with odd signs as one part of the address of the API', async () => {
  const api = standInApi()
  api.refuses('get', '/api/v1/orders/{number}', 'order_not_found', 404)

  await expect(shown('a?b')).rejects.toThrow('is not found')
  expect(api.calls).toEqual(['GET /api/v1/orders/a%3Fb'])
})

// P13
it('is not found for an order of somebody else, as for a number that no order has', async () => {
  standInApi().refuses('get', '/api/v1/orders/{number}', 'order_not_found', 404)

  await expect(shown()).rejects.toThrow('is not found')
})

it('sends a visitor who is not signed in to sign in, and back to the order', async () => {
  standInApi().refuses('get', '/api/v1/orders/{number}', 'unauthenticated', 401)

  await expect(shown()).rejects.toThrow(
    `goes to /login?next=${encodeURIComponent(`/account/orders/${SHOWN.number}`)}`,
  )
})

it('says so when the order does not come, with a reference for support', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', '/api/v1/orders/{number}', 'service_unavailable', 503)

  await shown()

  expect(screen.getByRole('alert').textContent).toContain(`${SHOP_NAME} is not available`)
  expect(document.body.textContent).toContain('request-1')
  expect(document.body.textContent).not.toContain(SHOWN.number)
})
