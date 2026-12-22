// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { OrderList } from '@/lib/orders'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { LIST, LISTED } from '@/test/orders'
import LoadingOrders from './loading'
import OrdersPage from './page'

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

const ORDERS = '/api/v1/orders'

/** The page as the server makes it, and drawn: PageFailed sends a visitor on only when it is drawn. */
async function show(searchParams: Record<string, string> = {}) {
  render(
    await OrdersPage({ params: Promise.resolve({}), searchParams: Promise.resolve(searchParams) }),
  )
}

const entries = () => within(screen.getByRole('main')).getAllByRole('listitem')

// P1
it('reads the first page once on the server, with the cookie of the visitor', async () => {
  const api = standInApi()
  api.answers('get', ORDERS, LIST)
  const sent: Headers[] = []
  const real = globalThis.fetch
  vi.stubGlobal('fetch', (request: Request) => {
    sent.push(request.headers)
    return real(request)
  })

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your orders')
  expect(api.calls).toEqual([`GET ${ORDERS}?page=1`])
  expect(sent[0]!.get('Cookie')).toBe('__Host-pk_session=abc')
  vi.unstubAllGlobals()
})

it('asks for the page of the address', async () => {
  const api = standInApi()
  api.answers('get', ORDERS, { ...LIST, page: 2, totalItems: 12, totalPages: 2 })

  await show({ page: '2' })

  expect(api.calls).toEqual([`GET ${ORDERS}?page=2`])
})

// P2
it('shows each order with what tells it apart, and leads to its page', async () => {
  standInApi().answers('get', ORDERS, LIST)

  await show()

  expect(screen.getByText('2 orders, the newest first')).toBeTruthy()
  const [cash, waiting] = entries() as [HTMLElement, HTMLElement]
  expect(within(cash).getByRole('link', { name: 'Order PK2612-00042' }).getAttribute('href')).toBe(
    '/account/orders/PK2612-00042',
  )
  expect(cash.textContent).toBe(
    'Order PK2612-00042Confirmed' +
      // A quarter past midnight in India, while it is still the 22nd in London.
      'Placed on 23 December 2026' +
      'Samsung Galaxy A56, Black, 128 GB and 1 more product' +
      '3 items, ₹61,046.50',
  )
  expect(waiting.textContent).toBe(
    'Order PK2612-00041Waiting for payment' +
      'Placed on 20 December 2026' +
      'Spigen Clear Case' +
      '1 item, ₹999.50',
  )
  expect(within(cash).getAllByRole('link')).toHaveLength(1)
  expect(screen.queryByRole('navigation', { name: 'Pages' })).toBeNull()
})

it('shows the picture of the first line without words of its own, and a frame where there is none', async () => {
  standInApi().answers('get', ORDERS, LIST)

  await show()

  const [cash, waiting] = entries() as [HTMLElement, HTMLElement]
  expect(cash.querySelector('img')?.getAttribute('alt')).toBe('')
  expect(waiting.querySelector('img')).toBeNull()
})

it('writes "more products" for an order of four lines', async () => {
  standInApi().answers('get', ORDERS, { ...LIST, items: [{ ...LISTED, lines: 4 }], totalItems: 1 })

  await show()

  expect(entries()[0]!.textContent).toContain('Black, 128 GB and 3 more products')
  expect(screen.getByText('One order, the newest first')).toBeTruthy()
})

it('shows what a shopper or an admin typed as text, never as markup', async () => {
  const typed = '<img src=x onerror="alert(1)">'
  standInApi().answers('get', ORDERS, {
    ...LIST,
    items: [{ ...LISTED, first: { ...LISTED.first, name: typed, brand: typed } }],
  })

  await show()

  expect(document.querySelector('img[src="x"]')).toBeNull()
  expect(entries()[0]!.textContent).toContain(typed)
})

// P3
it('leads through a long list, page by page', async () => {
  const middle: OrderList = { ...LIST, page: 2, totalItems: 23, totalPages: 3 }
  standInApi().answers('get', ORDERS, middle)

  await show({ page: '2' })

  const pages = within(screen.getByRole('navigation', { name: 'Pages' }))
  expect(pages.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/account/orders',
  )
  expect(pages.getByText('Page 2 of 3')).toBeTruthy()
  expect(pages.getByRole('link', { name: 'Next page' }).getAttribute('href')).toBe(
    '/account/orders?page=3',
  )
  expect(screen.getByText('23 orders, the newest first')).toBeTruthy()
})

// P4
it('says so when there is no order yet, and leads to the shop', async () => {
  standInApi().answers('get', ORDERS, { ...LIST, items: [], totalItems: 0, totalPages: 0 })

  await show()

  expect(screen.getByRole('heading', { level: 2 }).textContent).toBe('You have no orders yet')
  expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
  expect(screen.queryByRole('navigation', { name: 'Pages' })).toBeNull()
})

// P5
it('says that a page behind the last one is empty, and leads to the first', async () => {
  standInApi().answers('get', ORDERS, { ...LIST, items: [], page: 7, totalItems: 2 })

  await show({ page: '7' })

  expect(screen.getByRole('heading', { level: 2 }).textContent).toBe(
    'There is no page 7 of your orders',
  )
  expect(screen.getByRole('link', { name: 'To your newest orders' }).getAttribute('href')).toBe(
    '/account/orders',
  )
  expect(screen.queryByText('You have no orders yet')).toBeNull()
})

// P6
it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', ORDERS, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('alert').textContent).toContain(`${SHOP_NAME} is not available`)
  expect(document.body.textContent).toContain('request-1')
  expect(screen.queryByRole('list')).toBeNull()
})

it('sends a visitor who is not signed in to sign in, and back to the same page of the list', async () => {
  standInApi().refuses('get', ORDERS, 'unauthenticated', 401)

  await expect(show({ page: '3' })).rejects.toThrow(
    `goes to /login?next=${encodeURIComponent('/account/orders?page=3')}`,
  )
})

it.each(['abc', '-1', '1.5', '9999999999'])(
  'is not found for a page "%s", and asks the API nothing',
  async (page) => {
    const api = standInApi()

    await expect(show({ page })).rejects.toThrow('is not found')
    expect(api.calls).toEqual([])
  },
)

it('is not found for a page that the API does not take', async () => {
  standInApi().refuses('get', ORDERS, 'validation_failed', 400)

  await expect(show({ page: '0' })).rejects.toThrow('is not found')
})

// P7
it('shows boxes in the place of the list while it loads', () => {
  render(<LoadingOrders />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your orders')
  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading your orders')
})
