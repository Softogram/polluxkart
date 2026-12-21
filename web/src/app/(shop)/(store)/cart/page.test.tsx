// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { EMPTY_CART } from '@/lib/cart'
import { standInApi } from '@/test/api'
import { BLACK, CASE, cartOf } from '@/test/cart'
import CartPage from './page'

const headers = vi.hoisted(() => ({
  cookie: '__Host-pk_cart=abc',
  'x-forwarded-for': '203.0.113.7',
}))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers(headers)) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (to: string) => {
    throw new Error(`goes to ${to}`)
  },
}))

afterEach(cleanup)

it('shows the lines of this browser, asked once with its own cookie', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/cart', cartOf([BLACK, CASE]))
  const sent: Headers[] = []
  const real = globalThis.fetch
  vi.stubGlobal('fetch', (request: Request) => {
    sent.push(request.headers)
    return real(request)
  })

  render(await CartPage())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your cart')
  expect(screen.getAllByRole('listitem')).toHaveLength(2)
  expect(api.calls).toEqual(['GET /api/v1/cart'])
  expect(sent[0]!.get('Cookie')).toBe('__Host-pk_cart=abc')
})

it('says when the cart is empty, and leads to the shop', async () => {
  standInApi().answers('get', '/api/v1/cart', EMPTY_CART)

  render(await CartPage())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your cart is empty')
  expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
})

it('says so when the cart does not come, with a reference for support', async () => {
  const quiet = vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', '/api/v1/cart', 'internal_error', 500)

  render(await CartPage())

  expect(
    screen.getByText('Something went wrong on our side. Please try again in a moment.'),
  ).toBeDefined()
  expect(document.body.textContent).toContain('request-1')
  expect(screen.queryByRole('list')).toBeNull()
  quiet.mockRestore()
})
