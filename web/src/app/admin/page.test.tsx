// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { asTheServerSendsIt, inParts } from '@/test/server'
import type { OrderSummary } from './numbers'
import { ASHA_WAITS } from '@/test/reviews'
import AdminPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (address: string) => {
    throw new Error(`goes to ${address}`)
  },
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(cleanup)

const open = async () => render(await asTheServerSendsIt(await AdminPage()))

const ADMIN = { email: 'priya@example.com', role: 'ADMIN', hasPassword: true } as const

const SUMMARY: OrderSummary = {
  toPack: { orders: 2, inCash: 1, cashToCollectPaise: 3004800 },
  placedToday: {
    from: '2026-12-23',
    to: '2026-12-23',
    orders: 1,
    totalPaise: 3004800,
    byStatus: [{ status: 'CONFIRMED', orders: 1, totalPaise: 3004800 }],
  },
  placedInSevenDays: {
    from: '2026-12-17',
    to: '2026-12-23',
    orders: 3,
    totalPaise: 9004600,
    byStatus: [{ status: 'CONFIRMED', orders: 3, totalPaise: 9004600 }],
  },
}

const REVIEWS = '/api/v1/admin/reviews'

/** The oldest review that waits, written on Christmas, as the queue of one gives it. */
const WAITING = {
  items: [{ ...ASHA_WAITS, changedAt: '2026-12-25T06:00:00Z' }],
  page: 1,
  size: 1,
  totalItems: 3,
  totalPages: 3,
}

/** An admin, with the numbers of the orders, of the stock and of the reviews, or a refusal of one. */
function adminWith({ orders = true, stock = true, reviews = true } = {}) {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ADMIN)
  if (reviews) api.answers('get', REVIEWS, WAITING)
  else api.refuses('get', REVIEWS, 'service_unavailable', 503)
  if (orders) api.answers('get', '/api/v1/admin/orders/summary', SUMMARY)
  else api.refuses('get', '/api/v1/admin/orders/summary', 'service_unavailable', 503)
  if (stock) {
    api.answers('get', '/api/v1/admin/inventory/low-stock-limit', { units: 3, version: 0 })
    api.answers('get', '/api/v1/admin/catalog/skus/on-sale', {
      items: [{ sku: '1', code: 'A56', product: '1', productName: 'Galaxy A56', choices: '' }],
      nextCursor: null,
    })
    api.answers('get', '/api/v1/admin/inventory/stock', {
      items: [{ sku: '1', onHand: 1, reserved: 0, available: 1 }],
    })
  } else {
    api.refuses('get', '/api/v1/admin/inventory/low-stock-limit', 'service_unavailable', 503)
  }
  return api
}

it('shows the numbers of the day first, each a link to its list', async () => {
  const api = adminWith()

  await open()

  const page = within(screen.getByRole('main'))
  const toPack = within(await page.findByRole('region', { name: 'Waiting to be packed' }))
  expect(toPack.getByRole('link', { name: '2 orders' }).getAttribute('href')).toBe(
    '/admin/orders?sort=OLDEST&status=CONFIRMED',
  )
  expect(page.getByRole('region', { name: 'Placed today' })).toBeTruthy()
  expect(page.getByRole('region', { name: 'Placed in the last 7 days' })).toBeTruthy()
  const stock = within(await page.findByRole('region', { name: 'Low stock' }))
  expect(stock.getByRole('link', { name: '1 version' }).getAttribute('href')).toBe(
    '/admin/low-stock',
  )
  // The numbers come before the areas.
  const headings = page.getAllByRole('heading').map((heading) => heading.textContent)
  expect(headings).toEqual([
    'Admin',
    'Waiting to be packed',
    'Placed today',
    'Placed in the last 7 days',
    'Low stock',
    'Reviews waiting',
    'Everything in the admin area',
  ])
  // One call for the orders, however many there are; the stock asks as /admin/low-stock does; one for the reviews.
  expect(api.calls.toSorted()).toEqual([
    'GET /api/v1/admin/catalog/skus/on-sale?size=100',
    'GET /api/v1/admin/inventory/low-stock-limit',
    'GET /api/v1/admin/inventory/stock?sku=1',
    'GET /api/v1/admin/orders/summary',
    `GET ${REVIEWS}?status=PENDING&size=1`,
    'GET /api/v1/me',
  ])
})

it('still shows the stock when the orders could not be counted', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  adminWith({ orders: false })

  await open()

  const page = within(screen.getByRole('main'))
  const stock = within(await page.findByRole('region', { name: 'Low stock' }))
  expect(stock.getByRole('link', { name: '1 version' })).toBeTruthy()
  const orders = within(await page.findByRole('region', { name: 'Orders' }))
  expect(orders.getByRole('alert').textContent).toContain('We could not count the orders just now.')
  expect(orders.getByText('request-1')).toBeTruthy()
  expect(page.queryByRole('region', { name: 'Waiting to be packed' })).toBeNull()
})

it('still shows the orders when the stock could not be counted', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  adminWith({ stock: false })

  await open()

  const page = within(screen.getByRole('main'))
  const toPack = within(await page.findByRole('region', { name: 'Waiting to be packed' }))
  expect(toPack.getByRole('link', { name: '2 orders' })).toBeTruthy()
  const stock = within(await page.findByRole('alert'))
  expect(stock.getByText(/We could not count the stock just now./)).toBeTruthy()
  expect(
    page.getByRole('region', { name: 'Low stock' }).contains(stock.getByText('request-1')),
  ).toBe(true)
})

it('sends the frame first, and the orders while the stock is still being counted', async () => {
  adminWith()
  // Inventory never answers, as when it is slow.
  const answered = globalThis.fetch
  vi.stubGlobal('fetch', (request: Request) =>
    new URL(request.url).pathname.startsWith('/api/v1/admin/inventory/')
      ? new Promise(() => {})
      : answered(request),
  )

  const { first, parts } = await inParts(await AdminPage())

  // First: who is signed in, a box in the place of each part, and the areas.
  render(first)
  const page = within(screen.getByRole('main'))
  expect(page.getByText('priya@example.com')).toBeTruthy()
  expect(page.getAllByRole('status').map((status) => status.textContent)).toEqual([
    'Counting the orders',
    'Counting the stock',
    'Counting the reviews',
  ])
  expect(page.getByRole('region', { name: 'Everything in the admin area' })).toBeTruthy()
  expect(page.queryByRole('region', { name: 'Waiting to be packed' })).toBeNull()
  cleanup()
  // Then the orders, each part on its own: the stock that never comes does not hold them up.
  expect(parts).toHaveLength(3)
  render(await parts[0])
  expect(screen.getByRole('region', { name: 'Waiting to be packed' })).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'Low stock' })).toBeNull()
})

it('opens for an admin', async () => {
  adminWith()

  await open()

  const page = within(screen.getByRole('main'))
  await page.findByRole('region', { name: 'Low stock' })
  expect(page.getByText('priya@example.com')).toBeTruthy()
  expect(page.getByRole('link', { name: 'Categories' })).toBeTruthy()
  expect(page.getByRole('link', { name: 'Accounts' }).getAttribute('href')).toBe('/admin/users')
  expect(page.getByRole('link', { name: 'News bar' }).getAttribute('href')).toBe('/admin/news-bar')
  expect(page.getByRole('link', { name: 'Delivery fee' }).getAttribute('href')).toBe(
    '/admin/delivery-fee',
  )
  expect(page.getByRole('link', { name: 'Cash on Delivery' }).getAttribute('href')).toBe(
    '/admin/cash-on-delivery',
  )
  expect(page.getByRole('link', { name: 'Invoices' }).getAttribute('href')).toBe('/admin/invoices')
  expect(page.getByRole('link', { name: 'Tax settings' }).getAttribute('href')).toBe(
    '/admin/tax-settings',
  )
  expect(page.getByRole('link', { name: 'History of changes' }).getAttribute('href')).toBe(
    '/admin/audit',
  )
  // W13 of docs/design/test/issue-161-review-moderation.md
  expect(page.getByRole('link', { name: 'Reviews' }).getAttribute('href')).toBe('/admin/reviews')
  // The daily work comes first.
  const [orders] = within(
    page.getByRole('region', { name: 'Everything in the admin area' }),
  ).getAllByRole('listitem')
  expect(within(orders!).getByRole('link').getAttribute('href')).toBe('/admin/orders')
  expect(orders!.textContent).toBe(
    'OrdersEvery order, to find the ones to pack and send, and to answer a shopper about theirs.',
  )
})

// W9 of docs/design/test/issue-161-review-moderation.md
it('counts the reviews that wait, with the day of the oldest, linked to the queue', async () => {
  adminWith()

  await open()

  const reviews = within(
    await within(screen.getByRole('main')).findByRole('region', { name: 'Reviews waiting' }),
  )
  expect(reviews.getByRole('link', { name: '3 reviews' }).getAttribute('href')).toBe(
    '/admin/reviews',
  )
  expect(reviews.getByText('The oldest waits since 25 December 2026.')).toBeTruthy()
})

it('says on the dashboard when no review waits', async () => {
  const api = adminWith({ reviews: false })
  api.answers('get', REVIEWS, { items: [], page: 1, size: 1, totalItems: 0, totalPages: 0 })

  await open()

  const reviews = within(
    await within(screen.getByRole('main')).findByRole('region', { name: 'Reviews waiting' }),
  )
  expect(reviews.getByText('No review waits to be checked.')).toBeTruthy()
  expect(reviews.queryByRole('link')).toBeNull()
})

it('still shows the orders and the stock when the reviews could not be counted', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  adminWith({ reviews: false })

  await open()

  const page = within(screen.getByRole('main'))
  await page.findByRole('region', { name: 'Low stock' })
  expect(page.getByRole('region', { name: 'Waiting to be packed' })).toBeTruthy()
  const reviews = within(page.getByRole('region', { name: 'Reviews waiting' }))
  expect(reviews.getByRole('alert').textContent).toContain(
    'We could not count the reviews just now.',
  )
})

it('does not exist for a shopper', async () => {
  const account = { email: 'priya@example.com', role: 'CUSTOMER', hasPassword: true } as const
  standInApi().answers('get', '/api/v1/me', account)

  await expect(open()).rejects.toThrow('is not found')
})

it.each([
  ['unauthenticated', 401, 'goes to /login?next=%2Fadmin'],
  ['totp_required', 403, 'goes to /login/code?next=%2Fadmin'],
] as const)('leads to the next step of signing in (%s)', async (code, status, where) => {
  standInApi().refuses('get', '/api/v1/me', code, status)

  await expect(open()).rejects.toThrow(where)
})
