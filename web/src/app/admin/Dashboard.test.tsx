// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import { OrderNumbers, OrderNumbersLoading, StockNumbers, StockNumbersLoading } from './Dashboard'
import type { OrderSummary } from './numbers'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh: vi.fn() }) }))

afterEach(cleanup)

const SUMMARY = '/api/v1/admin/orders/summary'
const ON_SALE = '/api/v1/admin/catalog/skus/on-sale'
const STOCK = '/api/v1/admin/inventory/stock'
const LIMIT = '/api/v1/admin/inventory/low-stock-limit'

/** A day of the shop: 4 to pack, 3 of them in cash; 7 placed today; 12 in the last seven days. */
const DAY: OrderSummary = {
  toPack: { orders: 4, inCash: 3, cashToCollectPaise: 9004750 },
  placedToday: {
    from: '2026-12-23',
    to: '2026-12-23',
    orders: 7,
    totalPaise: 12000050,
    byStatus: [
      { status: 'PENDING_PAYMENT', orders: 2, totalPaise: 8000000 },
      { status: 'CONFIRMED', orders: 4, totalPaise: 3000050 },
      { status: 'CANCELLED', orders: 1, totalPaise: 1000000 },
    ],
  },
  placedInSevenDays: {
    from: '2026-12-17',
    to: '2026-12-23',
    orders: 12,
    totalPaise: 25999900,
    byStatus: [
      { status: 'PENDING_PAYMENT', orders: 2, totalPaise: 8000000 },
      { status: 'CONFIRMED', orders: 5, totalPaise: 5999900 },
      { status: 'SHIPPED', orders: 4, totalPaise: 11000000 },
      { status: 'CANCELLED', orders: 1, totalPaise: 1000000 },
    ],
  },
}

const NOTHING: OrderSummary = {
  toPack: { orders: 0, inCash: 0, cashToCollectPaise: 0 },
  placedToday: { from: '2026-12-23', to: '2026-12-23', orders: 0, totalPaise: 0, byStatus: [] },
  placedInSevenDays: {
    from: '2026-12-17',
    to: '2026-12-23',
    orders: 0,
    totalPaise: 0,
    byStatus: [],
  },
}

type OnSale = components['schemas']['SkuAdminOnSale']

const ON_SALE_ITEM = (sku: string): OnSale => ({
  sku,
  code: `CODE-${sku}`,
  product: 'product-1',
  productName: `Phone ${sku}`,
  choices: '',
})

/** A shop whose versions on sale have these numbers that can be sold, 100 to a part as catalog gives them. */
function shopWith(available: number[], limit = 3) {
  const api = standInApi()
  const items = available.map((_, index) => ON_SALE_ITEM(String(index + 1)))
  api.answers('get', LIMIT, { units: limit, version: 0 })
  api.answers('get', ON_SALE, (asked) => {
    const start = Number(asked.get('cursor') ?? 0)
    const end = start + Number(asked.get('size'))
    return { items: items.slice(start, end), nextCursor: end < items.length ? String(end) : null }
  })
  api.answers('get', STOCK, (asked) => ({
    items: asked.getAll('sku').map((sku) => {
      const onHand = available[Number(sku) - 1]!
      return { sku, onHand, reserved: 0, available: onHand }
    }),
  }))
  return api
}

const showOrders = async () => render(await OrderNumbers())
const showStock = async () => render(await StockNumbers())

const tile = (name: string) => within(screen.getByRole('region', { name }))
const hrefOf = (place: ReturnType<typeof tile>, name: string) =>
  place.getByRole('link', { name }).getAttribute('href')

/** Each row of a tile's table as its cells' words, without the head. */
const rowsOf = (place: ReturnType<typeof tile>) =>
  place
    .getAllByRole('row')
    .slice(1)
    .map((row) => [...row.querySelectorAll('th, td')].map((cell) => cell.textContent))

it('counts what waits to be packed, with the cash to collect, each number a link to its list', async () => {
  const api = standInApi()
  api.answers('get', SUMMARY, DAY)

  await showOrders()

  const toPack = tile('Waiting to be packed')
  expect(hrefOf(toPack, '4 orders')).toBe('/admin/orders?sort=OLDEST&status=CONFIRMED')
  expect(hrefOf(toPack, '3 paid in cash')).toBe(
    '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED',
  )
  expect(toPack.getByText('₹90,047.50 to collect')).toBeTruthy()
  expect(toPack.getByText(/^Confirmed orders: paid online, or to be paid in cash/)).toBeTruthy()
  expect(api.calls).toEqual([`GET ${SUMMARY}`])
})

it('shows the orders of each period with their value, and the same orders by where each stands now', async () => {
  standInApi().answers('get', SUMMARY, DAY)

  await showOrders()

  const today = tile('Placed today')
  expect(today.getByText('23 December 2026')).toBeTruthy()
  expect(hrefOf(today, '7 orders')).toBe('/admin/orders?from=2026-12-23&to=2026-12-23')
  expect(today.getByText('₹1,20,000.50')).toBeTruthy()
  expect(rowsOf(today)).toEqual([
    ['Waiting for payment', '2', '₹80,000'],
    ['Confirmed', '4', '₹30,000.50'],
    ['Cancelled', '1', '₹10,000'],
  ])
  expect(hrefOf(today, 'Waiting for payment')).toBe(
    '/admin/orders?from=2026-12-23&status=PENDING_PAYMENT&to=2026-12-23',
  )
  expect(hrefOf(today, 'Cancelled')).toBe(
    '/admin/orders?from=2026-12-23&status=CANCELLED&to=2026-12-23',
  )
  expect(
    today.getByText(/as each was placed. Orders that are not paid yet, or were cancelled/),
  ).toBeTruthy()

  const week = tile('Placed in the last 7 days')
  expect(week.getByText('17 to 23 December 2026')).toBeTruthy()
  expect(hrefOf(week, '12 orders')).toBe('/admin/orders?from=2026-12-17&to=2026-12-23')
  expect(week.getByText('₹2,59,999')).toBeTruthy()
  expect(rowsOf(week)).toEqual([
    ['Waiting for payment', '2', '₹80,000'],
    ['Confirmed', '5', '₹59,999'],
    ['Shipped', '4', '₹1,10,000'],
    ['Cancelled', '1', '₹10,000'],
  ])
  expect(hrefOf(week, 'Shipped')).toBe('/admin/orders?from=2026-12-17&status=SHIPPED&to=2026-12-23')
  // The numbers line up: every digit is as wide as the others, and they stand on the right.
  for (const cell of week.getAllByRole('cell')) {
    expect(cell.className).toContain('tabular-nums')
    expect(cell.className).toContain('text-right')
  }
})

it('says so when nothing waits and nothing was placed, and shows no zero as a number', async () => {
  standInApi().answers('get', SUMMARY, NOTHING)

  await showOrders()

  expect(tile('Waiting to be packed').getByText('No order waits to be packed.')).toBeTruthy()
  expect(tile('Placed today').getByText('No order was placed today.')).toBeTruthy()
  expect(
    tile('Placed in the last 7 days').getByText('No order was placed in these seven days.'),
  ).toBeTruthy()
  expect(screen.queryAllByRole('link')).toEqual([])
  expect(screen.queryAllByRole('table')).toEqual([])
  expect(document.body.textContent).not.toMatch(/₹0|\b0 order/)
})

it('says that none of the orders to pack is paid in cash', async () => {
  standInApi().answers('get', SUMMARY, {
    ...DAY,
    toPack: { orders: 1, inCash: 0, cashToCollectPaise: 0 },
  })

  await showOrders()

  const toPack = tile('Waiting to be packed')
  expect(hrefOf(toPack, '1 order')).toBe('/admin/orders?sort=OLDEST&status=CONFIRMED')
  expect(toPack.getByText('None of them is paid in cash.')).toBeTruthy()
  expect(toPack.queryByText(/to collect/)).toBeNull()
})

it('counts with Indian digit grouping', async () => {
  standInApi().answers('get', SUMMARY, {
    ...DAY,
    toPack: { orders: 123456, inCash: 1, cashToCollectPaise: 100 },
  })

  await showOrders()

  const toPack = tile('Waiting to be packed')
  expect(toPack.getByRole('link', { name: '1,23,456 orders' })).toBeTruthy()
  expect(toPack.getByRole('link', { name: '1 paid in cash' })).toBeTruthy()
  expect(toPack.getByText('₹1 to collect')).toBeTruthy()
})

it('says when the orders could not be counted, with the reference, and shows no number', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', SUMMARY, 'service_unavailable', 503)

  await showOrders()

  const orders = tile('Orders')
  expect(orders.getByRole('alert').textContent).toContain('We could not count the orders just now.')
  expect(orders.getByText('request-1')).toBeTruthy()
  expect(orders.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'Waiting to be packed' })).toBeNull()
  expect(document.body.textContent).not.toMatch(/\d+ orders?|₹/)
  // A failure of the API on our side is written down for us.
  expect(console.error).toHaveBeenCalled()
})

it('says only that something went wrong when our own code fails, and writes it down for us', async () => {
  const error = vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.answers('get', LIMIT, { units: 3, version: 0 })
  api.answers('get', ON_SALE, { items: [ON_SALE_ITEM('1')], nextCursor: null })
  // Inventory leaves the version out of its answer, which /admin/low-stock refuses too.
  api.answers('get', STOCK, { items: [] })

  await showStock()

  const stock = tile('Low stock')
  expect(stock.getByRole('alert').textContent).toContain(
    'We could not count the stock just now. Something went wrong on our side.',
  )
  expect(stock.queryByText(/Reference/)).toBeNull()
  expect(error).toHaveBeenCalled()
})

it('counts the versions that run low as /admin/low-stock does, and links there', async () => {
  shopWith([0, 5, 3, 1, 0, 9, 4])

  await showStock()

  const stock = tile('Low stock')
  expect(hrefOf(stock, '4 versions')).toBe('/admin/low-stock')
  expect(stock.getByText('2 versions are out of stock, and 2 more run low.')).toBeTruthy()
  expect(
    stock.getByText(
      'A version runs low when 3 or fewer can still be sold: the units in the shop, without those held for orders.',
    ),
  ).toBeTruthy()
})

it.each([
  [[], 'Nothing is on sale yet.'],
  [[4, 9], 'Nothing runs low.'],
])('has a sentence and no number when nothing is low (%j)', async (available, sentence) => {
  shopWith(available)

  await showStock()

  const stock = tile('Low stock')
  expect(stock.getByText(sentence)).toBeTruthy()
  expect(stock.queryAllByRole('link')).toEqual([])
})

it('counts with the limit that admins set, also none', async () => {
  shopWith([0, 1], 0)

  await showStock()

  const stock = tile('Low stock')
  expect(hrefOf(stock, '1 version')).toBe('/admin/low-stock')
  expect(stock.getByText('One version is out of stock.')).toBeTruthy()
  expect(stock.getByText(/^A version runs low when none can still be sold/)).toBeTruthy()
})

it('asks as /admin/low-stock asks: once for the limit, and twice for each hundred versions', async () => {
  const few = shopWith([1, 2])
  await showStock()
  expect(few.calls).toEqual([`GET ${LIMIT}`, `GET ${ON_SALE}?size=100`, `GET ${STOCK}?sku=1&sku=2`])
  cleanup()

  const more = shopWith(Array.from({ length: 150 }, () => 7))
  await showStock()
  expect(more.calls.length).toBe(1 + 2 * 2)
})

it('says when only a part of the versions on sale was looked at', async () => {
  const api = standInApi()
  api.answers('get', LIMIT, { units: 3, version: 0 })
  // A shop with more versions on sale than are ever looked at: catalog always has a next part.
  api.answers('get', ON_SALE, (asked) => {
    const start = Number(asked.get('cursor') ?? 0)
    return {
      items: Array.from({ length: 100 }, (_, index) => ON_SALE_ITEM(String(start + index + 1))),
      nextCursor: String(start + 100),
    }
  })
  api.answers('get', STOCK, (asked) => ({
    items: asked.getAll('sku').map((sku) => ({
      sku,
      onHand: sku === '7' ? 0 : 50,
      reserved: 0,
      available: sku === '7' ? 0 : 50,
    })),
  }))

  await showStock()

  const stock = tile('Low stock')
  expect(hrefOf(stock, '1 version')).toBe('/admin/low-stock')
  expect(
    stock.getByText('Only the first 5,000 versions on sale were looked at, so more may run low.'),
  ).toBeTruthy()
})

it('says when the stock could not be counted, with the reference', async () => {
  const api = standInApi()
  api.refuses('get', LIMIT, 'service_unavailable', 503)
  vi.spyOn(console, 'error').mockImplementation(() => {})

  await showStock()

  const stock = tile('Low stock')
  expect(stock.getByRole('alert').textContent).toContain('We could not count the stock just now.')
  expect(stock.getByText('request-1')).toBeTruthy()
  expect(stock.queryAllByRole('link')).toEqual([])
})

it('shows boxes as large as the tiles while they come, and says what comes', () => {
  render(
    <>
      <OrderNumbersLoading />
      <StockNumbersLoading />
    </>,
  )

  expect(screen.getAllByRole('status').map((status) => status.textContent)).toEqual([
    'Counting the orders',
    'Counting the stock',
  ])
  expect(document.querySelectorAll('.animate-pulse')).toHaveLength(4)
})
