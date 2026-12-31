// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { ASHA_WAITS } from '@/test/reviews'
import { asTheServerSendsIt, inParts } from '@/test/server'
import type { OrderSummary } from './numbers'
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
  packed: { orders: 4 },
  cashToCome: { orders: 1, totalPaise: 174900 },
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

const waiting = () =>
  within(within(screen.getByRole('main')).getByRole('region', { name: 'What waits for you' }))

/** Each line of what waits, as its link's words and where it leads. */
const linesOf = (place: ReturnType<typeof waiting>) =>
  place.getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')])

// W1 of docs/design/test/issue-424-admin-orders-look.md
it('says first what waits, each line leading to its list, then the orders placed', async () => {
  const api = adminWith()

  await open()

  const page = within(screen.getByRole('main'))
  expect(page.getByRole('heading', { level: 1 }).textContent).toBe('Start')
  expect(page.getByText('Signed in as priya@example.com')).toBeTruthy()
  expect(linesOf(waiting())).toEqual([
    ['2 orders to pack', '/admin/orders?sort=OLDEST&status=CONFIRMED'],
    ['4 orders packed, for the courier', '/admin/orders?sort=OLDEST&status=PACKED'],
    [
      '1 delivered order whose cash has not come',
      '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=DELIVERED',
    ],
    ['3 reviews to check', '/admin/reviews'],
    ['1 version runs low', '/admin/low-stock'],
  ])
  expect(
    waiting().getByText(
      '1 of them is paid in cash: ₹30,048 to collect at the door. The oldest first.',
    ),
  ).toBeTruthy()
  expect(
    waiting().getByText('₹1,749 that the courier collected at the door. The oldest first.'),
  ).toBeTruthy()
  expect(waiting().getByText('The oldest waits since 25 December 2026.')).toBeTruthy()
  expect(page.getAllByRole('heading').map((heading) => heading.textContent)).toEqual([
    'Start',
    'What waits for you',
    'Orders placed',
    'Today',
    'The last 7 days',
  ])
  // No list of every area: the menu names them.
  expect(page.queryByRole('link', { name: 'Tax settings' })).toBeNull()
  // One call for the orders, however many there are and however many parts show them; the stock asks as
  // /admin/low-stock does; one for the reviews.
  expect(api.calls.toSorted()).toEqual([
    'GET /api/v1/admin/catalog/skus/on-sale?size=100',
    'GET /api/v1/admin/inventory/low-stock-limit',
    'GET /api/v1/admin/inventory/stock?sku=1',
    'GET /api/v1/admin/orders/summary',
    `GET ${REVIEWS}?status=PENDING&size=1`,
    'GET /api/v1/me',
  ])
})

// W2
it('still shows the stock and the reviews when the orders could not be counted', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  adminWith({ orders: false })

  await open()

  expect(linesOf(waiting()).map(([words]) => words)).toEqual([
    '3 reviews to check',
    '1 version runs low',
  ])
  const [orders, placed] = within(screen.getByRole('main')).getAllByRole('alert')
  expect(orders!.textContent).toContain('We could not count the orders just now.')
  expect(placed!.textContent).toContain('We could not count the orders placed just now.')
  expect(within(screen.getByRole('main')).getAllByText('request-1')).toHaveLength(2)
  expect(screen.queryByRole('region', { name: 'Today' })).toBeNull()
})

// W2
it('still shows the orders when the stock could not be counted', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  adminWith({ stock: false })

  await open()

  expect(waiting().getByRole('link', { name: '2 orders to pack' })).toBeTruthy()
  expect(waiting().getByRole('alert').textContent).toContain(
    'We could not count the stock just now.',
  )
  expect(waiting().queryByRole('link', { name: /runs? low/ })).toBeNull()
})

// W2
it('still shows the orders and the stock when the reviews could not be counted', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  adminWith({ reviews: false })

  await open()

  expect(waiting().getByRole('link', { name: '2 orders to pack' })).toBeTruthy()
  expect(waiting().getByRole('link', { name: '1 version runs low' })).toBeTruthy()
  expect(waiting().getByRole('alert').textContent).toContain(
    'We could not count the reviews just now.',
  )
})

// W3
it('sends the page first, and the orders while the stock is still being counted', async () => {
  adminWith()
  // Inventory never answers, as when it is slow.
  const answered = globalThis.fetch
  vi.stubGlobal('fetch', (request: Request) =>
    new URL(request.url).pathname.startsWith('/api/v1/admin/inventory/')
      ? new Promise(() => {})
      : answered(request),
  )

  const { first, parts } = await inParts(await AdminPage())

  // First: who is signed in, and boxes in the place of each part.
  render(first)
  const page = within(screen.getByRole('main'))
  expect(page.getByText('Signed in as priya@example.com')).toBeTruthy()
  expect(page.getAllByRole('status').map((status) => status.textContent)).toEqual([
    'Counting the orders',
    'Counting the reviews',
    'Counting the stock',
    'Counting the orders placed',
  ])
  expect(page.queryByRole('link', { name: '2 orders to pack' })).toBeNull()
  cleanup()
  // Then the orders, each part on its own: the stock that never comes does not hold them up.
  expect(parts).toHaveLength(4)
  render(<ul>{await parts[0]}</ul>)
  expect(screen.getByRole('link', { name: '2 orders to pack' })).toBeTruthy()
  cleanup()
  render(await parts[3])
  expect(screen.getByRole('region', { name: 'Today' })).toBeTruthy()
})

// W4
it('says when no review waits, and the line still leads to the queue', async () => {
  const api = adminWith({ reviews: false })
  api.answers('get', REVIEWS, { items: [], page: 1, size: 1, totalItems: 0, totalPages: 0 })

  await open()

  expect(waiting().getByRole('link', { name: '0 reviews to check' }).getAttribute('href')).toBe(
    '/admin/reviews',
  )
  expect(
    waiting().getByText('Nobody else reads a review until an admin publishes it.'),
  ).toBeTruthy()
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
