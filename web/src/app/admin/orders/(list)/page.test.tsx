// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import type { AdminListedOrder } from '../words'
import LoadingOrders from './loading'
import OrdersPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/orders',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const ORDERS = '/api/v1/admin/orders'
const NAMES = '/api/v1/admin/users/names'

const IN_CASH = {
  number: 'PK2612-00042',
  // Already the next day in India.
  placedAt: '2026-12-21T20:35:00Z',
  status: 'CONFIRMED',
  paymentMethod: 'CASH_ON_DELIVERY',
  paymentStatus: 'COD_PENDING',
  units: 3,
  totalPaise: 6_004_700,
  lines: 2,
  first: { name: 'Galaxy A56', brand: 'Samsung', choices: 'Black' },
} satisfies AdminListedOrder

const ONLINE = {
  number: 'PK2612-00041',
  placedAt: '2026-12-21T09:30:00Z',
  status: 'PENDING_PAYMENT',
  paymentMethod: 'ONLINE',
  paymentStatus: 'AWAITING',
  units: 1,
  totalPaise: 199_900,
  lines: 1,
  first: { name: 'Clear Case', brand: 'Spigen', choices: '' },
} satisfies AdminListedOrder

function listOf(
  items: AdminListedOrder[],
  { page = 1, totalItems = items.length, totalPages = 1 } = {},
) {
  return { items, page, size: 50, totalItems, totalPages }
}

async function show(searchParams: Record<string, string> = {}) {
  render(
    await OrdersPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(searchParams),
    }),
  )
}

const main = () => within(screen.getByRole('main'))

// P1
it('lists each order with what an admin needs to tell them apart, and no person', async () => {
  const api = standInApi()
  api.answers('get', ORDERS, listOf([IN_CASH, ONLINE]))

  await show()

  expect(screen.getByText('2 orders, the newest first')).toBeTruthy()
  const table = main().getByRole('table', { name: 'Orders, the newest first' })
  expect(
    within(table)
      .getAllByRole('columnheader')
      .map((cell) => cell.textContent),
  ).toEqual(['Order', 'Total'])
  const [, cash, online] = within(table).getAllByRole('row') as [
    HTMLElement,
    HTMLElement,
    HTMLElement,
  ]
  expect(within(cash).getByRole('link', { name: 'PK2612-00042' }).getAttribute('href')).toBe(
    '/admin/orders/PK2612-00042',
  )
  expect(cash.textContent).toContain('Confirmed')
  expect(cash.textContent).toContain(
    '22 December 2026 at 2:05 am · Cash on Delivery, ₹60,047 to collect',
  )
  expect(cash.textContent).toContain('Samsung Galaxy A56, Black and 1 more product')
  expect(cash.textContent).toContain('₹60,047')
  expect(cash.textContent).toContain('3 items')
  expect(online.textContent).toContain('Waiting for payment')
  expect(online.textContent).toContain('21 December 2026 at 3:00 pm · Online, not paid yet')
  expect(online.textContent).toContain('Spigen Clear Case')
  expect(online.textContent).not.toContain('more product')
  expect(online.textContent).toContain('1 item')
  expect(api.calls).toEqual([`GET ${ORDERS}?page=1`])
})

// P2
it('asks for what the address says, and keeps it in the fields', async () => {
  const api = standInApi()
  api.answers('get', ORDERS, listOf([IN_CASH], { page: 2, totalItems: 1051, totalPages: 22 }))

  await show({
    number: '0042',
    status: 'CONFIRMED',
    paymentMethod: 'CASH_ON_DELIVERY',
    paymentStatus: 'COD_PENDING',
    from: '2026-12-01',
    to: '2026-12-31',
    sort: 'OLDEST',
    page: '2',
    utm_source: 'x',
  })

  expect(api.calls).toEqual([
    `GET ${ORDERS}?number=0042&status=CONFIRMED&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&from=2026-12-01&to=2026-12-31&sort=OLDEST&page=2`,
  ])
  const search = within(screen.getByRole('search'))
  expect(search.getByLabelText<HTMLInputElement>('Order number').value).toBe('0042')
  expect(search.getByLabelText<HTMLSelectElement>('Status').value).toBe('CONFIRMED')
  expect(search.getByLabelText<HTMLSelectElement>('Way to pay').value).toBe('CASH_ON_DELIVERY')
  expect(search.getByLabelText<HTMLSelectElement>('Payment').value).toBe('COD_PENDING')
  expect(search.getByLabelText<HTMLInputElement>('From').value).toBe('2026-12-01')
  expect(search.getByLabelText<HTMLInputElement>('Until').value).toBe('2026-12-31')
  expect(search.getByLabelText<HTMLSelectElement>('Order').value).toBe('OLDEST')
  // Grouped as the dashboard groups the number that links here (#163).
  expect(screen.getByText('1,051 orders, the oldest first')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
  )
})

// P3
it('counts one order in words, in the order that was asked for', async () => {
  standInApi().answers('get', ORDERS, listOf([IN_CASH]))

  await show({ sort: 'OLDEST' })

  expect(screen.getByText('One order, the oldest first')).toBeTruthy()
  expect(screen.getByRole('table', { name: 'Orders, the oldest first' })).toBeTruthy()
})

// P4
it('names the filters that leave nothing, and takes away one at a time', async () => {
  standInApi().answers('get', ORDERS, listOf([]))

  await show({ status: 'CONFIRMED', from: '2026-12-01', page: '9' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  const links = Object.fromEntries(
    screen
      .getAllByRole('link', { name: /^Take away/ })
      .map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
  expect(links).toEqual({
    'Take away Status: Confirmed': '/admin/orders?from=2026-12-01',
    'Take away From 1 December 2026': '/admin/orders?status=CONFIRMED',
    'Take away Page 9': '/admin/orders?from=2026-12-01&status=CONFIRMED',
  })
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/admin/orders',
  )
  expect(screen.queryByRole('table')).toBeNull()
})

// P5
it.each<Record<string, string>>([{}, { sort: 'NEWEST' }])(
  'says when there is no order at all, which is not the same as no match (%o)',
  async (address) => {
    standInApi().answers('get', ORDERS, listOf([]))

    await show(address)

    expect(screen.getByRole('heading', { name: 'No order yet' })).toBeTruthy()
    expect(screen.getByText('Orders show up here once shoppers place them.')).toBeTruthy()
    expect(screen.queryByRole('search')).toBeNull()
  },
)

it('names the order of a list that matches nothing, which is a filter too', async () => {
  standInApi().answers('get', ORDERS, listOf([]))

  await show({ sort: 'OLDEST' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  expect(
    screen.getByRole('link', { name: 'Take away The oldest first' }).getAttribute('href'),
  ).toBe('/admin/orders')
})

// P6
it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', ORDERS, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})

it('is not found for a filter that the API refuses', async () => {
  standInApi().refuses('get', ORDERS, 'validation_failed', 400)

  await expect(show({ status: 'LOST' })).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

// P7
it('shows boxes in the place of the list while it loads', () => {
  render(<LoadingOrders />)

  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the orders')
})

// P8
it('says whose orders it lists, and keeps the account when the form is sent again', async () => {
  const api = standInApi()
  api.answers('get', ORDERS, listOf([IN_CASH]))
  api.answers('get', NAMES, { items: [{ id: 'priya', name: 'Priya Sharma' }] })

  await show({ shopper: 'priya' })

  expect(api.calls.toSorted()).toEqual([
    `GET ${ORDERS}?shopper=priya&page=1`,
    `GET ${NAMES}?id=priya`,
  ])
  expect(main().getByText('The orders of Priya Sharma')).toBeTruthy()
  expect(main().getByRole('link', { name: 'Show every order' }).getAttribute('href')).toBe(
    '/admin/orders',
  )
  const kept = screen.getByRole('search').querySelector<HTMLInputElement>('input[type=hidden]')
  expect([kept?.name, kept?.value]).toEqual(['shopper', 'priya'])
})

it('names an account that was deleted, whose orders are still there', async () => {
  const api = standInApi()
  api.answers('get', ORDERS, listOf([IN_CASH]))
  api.answers('get', NAMES, { items: [] })

  await show({ shopper: 'gone' })

  expect(main().getByText('The orders of an account that was deleted')).toBeTruthy()
})

// P9
it('leads to the orders that wait to be packed, the oldest first', async () => {
  standInApi().answers('get', ORDERS, listOf([IN_CASH]))

  await show()

  expect(
    main()
      .getByRole('link', { name: 'Waiting to be packed, the oldest first' })
      .getAttribute('href'),
  ).toBe('/admin/orders?sort=OLDEST&status=CONFIRMED')
})
