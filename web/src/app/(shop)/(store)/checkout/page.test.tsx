// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { forgetCart } from '@/lib/known-cart'
import { standInApi } from '@/test/api'
import { cartOf, BLACK } from '@/test/cart'
import { HOME, OFFICE, QUOTE } from '@/test/checkout'
import CheckoutPage from './page'

const headers = vi.hoisted(() => ({ cookie: '__Host-pk_session=abc' }))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers(headers)) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (to: string) => {
    throw new Error(`goes to ${to}`)
  },
}))

afterEach(() => {
  cleanup()
  forgetCart()
})

const at = (asked: Record<string, string> = {}) => ({
  params: Promise.resolve({}),
  searchParams: Promise.resolve(asked),
})

it('reads the address book once on the server, with the cookie of the visitor', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me/addresses', { items: [HOME, OFFICE] })
  api.answers('get', '/api/v1/cart', cartOf([BLACK]))
  api.answers('post', '/api/v1/checkout/quote', QUOTE)
  const sent: Headers[] = []
  const real = globalThis.fetch
  vi.stubGlobal('fetch', (request: Request) => {
    sent.push(request.headers)
    return real(request)
  })

  render(await CheckoutPage(at({ address: OFFICE.id, pay: 'cash' })))

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Checkout')
  expect(await screen.findByRole('radio', { name: /12 MG Road/ })).toHaveProperty('checked', true)
  expect(api.calls.filter((call) => call.includes('addresses'))).toEqual([
    'GET /api/v1/me/addresses',
  ])
  expect(api.calls[0]).toBe('GET /api/v1/me/addresses')
  expect(sent[0]!.get('Cookie')).toBe('__Host-pk_session=abc')
  expect(api.sent).toEqual([{ addressId: OFFICE.id, paymentMethod: 'CASH_ON_DELIVERY' }])
})

it('asks for the cart and the quote from the browser, for the default address', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me/addresses', { items: [HOME, OFFICE] })
  api.answers('get', '/api/v1/cart', cartOf([BLACK]))
  api.answers('post', '/api/v1/checkout/quote', QUOTE)

  render(await CheckoutPage(at({ address: 'deleted in another tab' })))

  expect(await screen.findByText('₹61,111')).toBeDefined()
  expect(screen.getByRole('radio', { name: /Flat 4B/ })).toHaveProperty('checked', true)
  expect(api.sent).toEqual([{ addressId: HOME.id, paymentMethod: 'ONLINE' }])
})

it('sends a stranger to sign in, and back to the checkout', async () => {
  standInApi().refuses('get', '/api/v1/me/addresses', 'unauthenticated', 401)

  // PageFailed sends them, with the page to come back to: its own test shows how.
  expect((await CheckoutPage(at())).props).toMatchObject({ page: '/checkout' })
})

it('says so when the address book does not come, with a reference for support', async () => {
  const quiet = vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', '/api/v1/me/addresses', 'internal_error', 500)

  render(await CheckoutPage(at()))

  expect(
    screen.getByText('Something went wrong on our side. Please try again in a moment.'),
  ).toBeDefined()
  expect(document.body.textContent).toContain('request-1')
  quiet.mockRestore()
})
