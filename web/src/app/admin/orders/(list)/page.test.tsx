// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { asTheServerSendsIt } from '@/test/server'
import type { OrderSummary } from '../../numbers'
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
const SUMMARY = '/api/v1/admin/orders/summary'

/** The numbers of the shop, of which the tab "To pack" shows the first. */
const NUMBERS: OrderSummary = {
  toPack: { orders: 3, inCash: 1, cashToCollectPaise: 6_004_700 },
  packed: { orders: 0 },
  cashToCome: { orders: 0, totalPaise: 0 },
  placedToday: { from: '2026-12-22', to: '2026-12-22', orders: 0, totalPaise: 0, byStatus: [] },
  placedInSevenDays: {
    from: '2026-12-16',
    to: '2026-12-22',
    orders: 0,
    totalPaise: 0,
    byStatus: [],
  },
}

/** The API of a shop with these orders, and the numbers of the tabs. */
function shopWith(...lists: Parameters<typeof listOf>) {
  const api = standInApi()
  api.answers('get', ORDERS, listOf(...lists))
  api.answers('get', SUMMARY, NUMBERS)
  return api
}

const PICTURE = {
  alt: 'Galaxy A56 in black, from the front',
  files: [
    { address: 'https://media.example/a-320.webp', width: 320, height: 320 },
    { address: 'https://media.example/a-640.webp', width: 640, height: 640 },
  ],
}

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
  first: { name: 'Galaxy A56', brand: 'Samsung', choices: 'Black', picture: PICTURE },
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
  first: { name: 'Clear Case', brand: 'Spigen', choices: '', picture: null },
} satisfies AdminListedOrder

function listOf(
  items: AdminListedOrder[],
  { page = 1, totalItems = items.length, totalPages = 1 } = {},
) {
  return { items, page, size: 50, totalItems, totalPages }
}

async function show(searchParams: Record<string, string> = {}) {
  render(
    await asTheServerSendsIt(
      await OrdersPage({
        params: Promise.resolve({}),
        searchParams: Promise.resolve(searchParams),
      }),
    ),
  )
}

const main = () => within(screen.getByRole('main'))
/** The cards that a phone shows in the place of the table. */
const cards = (name: string) => within(main().getByRole('list', { name }))

// P1, and L1 of docs/design/test/issue-424-admin-orders-look.md
it('lists each order with what an admin needs to tell them apart, and no person', async () => {
  const api = shopWith([IN_CASH, ONLINE])

  await show()

  expect(main().getByRole('heading', { level: 1 }).textContent).toBe('Orders')
  expect(main().getByText('Open an order to see whom it goes to and what to pack.')).toBeTruthy()
  expect(
    screen.getByText(
      '2 orders, the newest first. An order is confirmed once it is paid, or at once when it is paid in cash.',
    ),
  ).toBeTruthy()
  // On a laptop, a table.
  const table = main().getByRole('table', { name: 'Orders, the newest first' })
  expect(table.className).toMatch(/^hidden .*lg:table$/)
  expect(
    within(table)
      .getAllByRole('columnheader')
      .map((cell) => cell.textContent),
  ).toEqual(['Order', 'Placed', 'What', 'Payment', 'Where it stands', 'Total'])
  const [, cash, online] = within(table).getAllByRole('row') as [
    HTMLElement,
    HTMLElement,
    HTMLElement,
  ]
  expect(
    within(cash)
      .getAllByRole('cell')
      .map((cell) => cell.textContent),
  ).toEqual([
    'PK2612-00042',
    '22 December 2026 at 2:05 am',
    'Samsung Galaxy A56, Black and 1 more product',
    'Cash on Delivery, ₹60,047 to collect',
    'Confirmed',
    '₹60,0473 items',
  ])
  expect(within(cash).getByRole('link', { name: 'PK2612-00042' }).getAttribute('href')).toBe(
    '/admin/orders/PK2612-00042',
  )
  // The picture that the checkout showed, as small as a row, which the name beside it says.
  const picture = cash.querySelector('img')!
  expect([picture.getAttribute('alt'), picture.getAttribute('sizes')]).toEqual(['', '40px'])
  expect(picture.className).toContain('size-10')
  expect(
    within(online)
      .getAllByRole('cell')
      .map((cell) => cell.textContent),
  ).toEqual([
    'PK2612-00041',
    '21 December 2026 at 3:00 pm',
    'Spigen Clear Case',
    'Online, not paid yet',
    'Waiting for payment',
    '₹1,9991 item',
  ])
  expect(online.querySelector('img')).toBeNull()
  // On a phone, a card for each, which the number leads from as a whole.
  const list = main().getByRole('list', { name: 'Orders, the newest first' })
  expect(list.className).toContain('lg:hidden')
  const [first, second] = cards('Orders, the newest first').getAllByRole('listitem')
  expect(first!.textContent).toBe(
    'PK2612-00042ConfirmedSamsung Galaxy A56, Black and 1 more productCash on Delivery, ₹60,047 to collect₹60,04722 December 2026 at 2:05 am · 3 items',
  )
  expect(within(first!).getByRole('link').getAttribute('href')).toBe('/admin/orders/PK2612-00042')
  expect(within(first!).getByRole('link').className).toContain('before:inset-0')
  expect(first!.querySelector('img')!.getAttribute('sizes')).toBe('48px')
  expect(second!.textContent).toContain('Spigen Clear Case')
  expect(api.calls.toSorted()).toEqual([`GET ${SUMMARY}`, `GET ${ORDERS}?page=1`])
})

// P2
it('asks for what the address says, and keeps it in the fields', async () => {
  const api = shopWith([IN_CASH], { page: 2, totalItems: 1051, totalPages: 22 })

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

  expect(api.calls.toSorted()).toEqual([
    `GET ${SUMMARY}`,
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
  // On a phone, the six filters stand behind a button that says how many are chosen.
  expect(search.getByRole('button', { name: 'Filters (6)' })).toBeTruthy()
  // Grouped as the start page groups the number that links here (#163).
  expect(screen.getByText(/^1,051 orders, the oldest first\./)).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
  )
})

// P3
it('counts one order in words, in the order that was asked for', async () => {
  shopWith([IN_CASH])

  await show({ sort: 'OLDEST' })

  expect(screen.getByText(/^One order, the oldest first\./)).toBeTruthy()
  expect(screen.getByRole('table', { name: 'Orders, the oldest first' })).toBeTruthy()
  expect(screen.getByRole('list', { name: 'Orders, the oldest first' })).toBeTruthy()
})

// P4
it('names the filters that leave nothing, and takes away one at a time', async () => {
  shopWith([])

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
  expect(screen.queryByRole('list', { name: /^Orders/ })).toBeNull()
})

// P5
it.each<Record<string, string>>([{}, { sort: 'NEWEST' }])(
  'says when there is no order at all, which is not the same as no match (%o)',
  async (address) => {
    standInApi().answers('get', ORDERS, listOf([]))

    await show(address)

    expect(screen.getByRole('heading', { name: 'No order yet' })).toBeTruthy()
    expect(screen.getByText('Orders show up here once shoppers place them.')).toBeTruthy()
    expect(screen.getByRole('link', { name: 'To the start of admin' }).getAttribute('href')).toBe(
      '/admin',
    )
    expect(screen.queryByRole('search')).toBeNull()
    expect(screen.queryByRole('navigation', { name: 'Orders by where they stand' })).toBeNull()
  },
)

it('names the order of a list that matches nothing, which is a filter too', async () => {
  shopWith([])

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
  const api = shopWith([IN_CASH])
  api.answers('get', NAMES, { items: [{ id: 'priya', name: 'Priya Sharma' }] })

  await show({ shopper: 'priya' })

  expect(api.calls.toSorted()).toEqual([
    `GET ${SUMMARY}`,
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
  const api = shopWith([IN_CASH])
  api.answers('get', NAMES, { items: [] })

  await show({ shopper: 'gone' })

  expect(main().getByText('The orders of an account that was deleted')).toBeTruthy()
})

// P9, and L2 of #424
it('leads to the lists that admins open most, and marks the one shown', async () => {
  shopWith([IN_CASH])

  await show({ sort: 'OLDEST', status: 'CONFIRMED', page: '2' })

  const tabs = within(main().getByRole('navigation', { name: 'Orders by where they stand' }))
  expect(
    tabs.getAllByRole('link').map((tab) => [tab.textContent, tab.getAttribute('href')]),
  ).toEqual([
    ['All', '/admin/orders'],
    ['To pack3, 3 waiting', '/admin/orders?sort=OLDEST&status=CONFIRMED'],
    ['Packed', '/admin/orders?sort=OLDEST&status=PACKED'],
    ['Shipped', '/admin/orders?sort=OLDEST&status=SHIPPED'],
    ['Waiting for payment', '/admin/orders?sort=OLDEST&status=PENDING_PAYMENT'],
    ['Returns', '/admin/orders?sort=OLDEST&status=RETURN_REQUESTED'],
  ])
  const shown = tabs.getByRole('link', { name: 'To pack, 3 waiting' })
  expect(shown.getAttribute('aria-current')).toBe('page')
  expect(shown.className).toContain('bg-secondary')
  expect(tabs.getAllByRole('link').filter((tab) => tab.hasAttribute('aria-current'))).toEqual([
    shown,
  ])
})

// L2
it.each<[Record<string, string>, string | null]>([
  [{}, 'All'],
  [{ sort: 'NEWEST', page: '3' }, 'All'],
  [{ status: 'PACKED', sort: 'OLDEST' }, 'Packed'],
  // Another order, or another filter as well, is not the list of a tab.
  [{ status: 'PACKED' }, null],
  [{ status: 'PACKED', sort: 'OLDEST', paymentMethod: 'ONLINE' }, null],
  [{ shopper: 'priya' }, null],
])('marks the tab of the list %o', async (address, tab) => {
  const api = shopWith([IN_CASH])
  if (address.shopper) api.answers('get', NAMES, { items: [] })

  await show(address)

  const tabs = within(main().getByRole('navigation', { name: 'Orders by where they stand' }))
  expect(
    tabs
      .getAllByRole('link')
      .filter((link) => link.getAttribute('aria-current') === 'page')
      .map((link) => link.textContent),
  ).toEqual(tab === null ? [] : [tab])
})

// L2
it.each([
  [
    'no order waits',
    () => ({ ...NUMBERS, toPack: { orders: 0, inCash: 0, cashToCollectPaise: 0 } }),
  ],
  ['the numbers do not come', null],
])('shows the tab "To pack" without a number when %s', async (_, numbers) => {
  const api = standInApi()
  api.answers('get', ORDERS, listOf([IN_CASH]))
  if (numbers) api.answers('get', SUMMARY, numbers())
  else api.refuses('get', SUMMARY, 'service_unavailable', 503)

  await show()

  const tabs = within(main().getByRole('navigation', { name: 'Orders by where they stand' }))
  expect(tabs.getByRole('link', { name: 'To pack' }).textContent).toBe('To pack')
  expect(main().getByRole('table')).toBeTruthy()
})

// L3
it('keeps the order number in sight, and ends the filters of a phone with a button that shows them', async () => {
  shopWith([IN_CASH])

  await show()

  const search = within(screen.getByRole('search'))
  expect(search.getByRole('button', { name: 'Filters' })).toBeTruthy()
  const panel = screen.getByRole('search').querySelector('dialog')!
  expect(panel.contains(search.getByLabelText('Order number'))).toBe(false)
  for (const field of ['Status', 'Way to pay', 'Payment', 'From', 'Until', 'Order']) {
    expect(panel.contains(search.getByLabelText(field)), field).toBe(true)
  }
  // One "Search" for a phone beside the number, one for a laptop after the filters, and "Show the orders" in the panel.
  const sends = search
    .getAllByRole('button', { hidden: true })
    .filter((button) => button.getAttribute('type') === 'submit')
    .map((button) => [button.textContent, button.parentElement!.className])
  expect(sends).toEqual([
    ['Search', 'lg:hidden'],
    ['Search', 'hidden lg:block'],
    ['Show the orders', 'pt-2 lg:hidden'],
  ])
})
