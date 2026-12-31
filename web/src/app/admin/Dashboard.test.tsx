// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { explain } from '@/lib/api/explain'
import { ApiError } from '@/lib/api/errors'
import { GENERAL } from '@/lib/api/general'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import { LinesLoading, OrdersPlaced, OrdersWaiting, PlacedLoading, StockWaiting } from './Dashboard'
import { readOrderSummary, type OrderSummary } from './numbers'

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
  packed: { orders: 2 },
  cashToCome: { orders: 3, totalPaise: 524700 },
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
  packed: { orders: 0 },
  cashToCome: { orders: 0, totalPaise: 0 },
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

/** The numbers as the page reads them: once, for every part that shows them. */
const read = () => {
  const summary = readOrderSummary()
  summary.catch(() => {})
  return summary
}
const showOrders = async () => render(<ul>{await OrdersWaiting({ summary: read() })}</ul>)
const showPlaced = async () => render(await OrdersPlaced({ summary: read() }))
const showStock = async () => render(<ul>{await StockWaiting()}</ul>)

/** Each line of what waits as its link's words and where it leads, and its sentence. */
const linesOf = () =>
  screen.getAllByRole('listitem').map((line) => {
    const link = within(line).queryByRole('link')
    return [link?.textContent, link?.getAttribute('href'), line.querySelector('p + p')?.textContent]
  })

const tile = (name: string) => within(screen.getByRole('region', { name }))
const hrefOf = (place: ReturnType<typeof tile>, name: string) =>
  place.getByRole('link', { name }).getAttribute('href')

/** Each row of a tile's table as its cells' words, without the head. */
const rowsOf = (place: ReturnType<typeof tile>) =>
  place
    .getAllByRole('row')
    .slice(1)
    .map((row) => [...row.querySelectorAll('th, td')].map((cell) => cell.textContent))

// W5 of docs/design/test/issue-424-admin-orders-look.md
it('counts what waits to be packed, packed and whose cash has not come, each a link to its list', async () => {
  const api = standInApi()
  api.answers('get', SUMMARY, DAY)

  await showOrders()

  expect(linesOf()).toEqual([
    [
      '4 orders to pack',
      '/admin/orders?sort=OLDEST&status=CONFIRMED',
      '3 of them are paid in cash: ₹90,047.50 to collect at the door. The oldest first.',
    ],
    [
      '2 orders packed, for the courier',
      '/admin/orders?sort=OLDEST&status=PACKED',
      'Packed and not shipped yet. The oldest first.',
    ],
    [
      '3 delivered orders whose cash has not come',
      '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=DELIVERED',
      '₹5,247 that the courier collected at the door. The oldest first.',
    ],
  ])
  expect(api.calls).toEqual([`GET ${SUMMARY}`])
})

// W5
it('says so when nothing waits, and still leads to each list', async () => {
  standInApi().answers('get', SUMMARY, NOTHING)

  await showOrders()

  expect(linesOf()).toEqual([
    [
      '0 orders to pack',
      '/admin/orders?sort=OLDEST&status=CONFIRMED',
      'None of them is paid in cash. The oldest first.',
    ],
    [
      '0 orders packed, for the courier',
      '/admin/orders?sort=OLDEST&status=PACKED',
      'Packed and not shipped yet. The oldest first.',
    ],
    [
      '0 delivered orders whose cash has not come',
      '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=DELIVERED',
      'The courier owes the shop no cash of a delivered order.',
    ],
  ])
  expect(document.body.textContent).not.toMatch(/₹0/)
})

// W5
it('counts one with its own words, and many with Indian digit grouping', async () => {
  standInApi().answers('get', SUMMARY, {
    ...DAY,
    toPack: { orders: 123456, inCash: 1, cashToCollectPaise: 100 },
    packed: { orders: 1 },
    cashToCome: { orders: 1, totalPaise: 100 },
  })

  await showOrders()

  expect(linesOf().map(([words, , sentence]) => [words, sentence])).toEqual([
    [
      '1,23,456 orders to pack',
      '1 of them is paid in cash: ₹1 to collect at the door. The oldest first.',
    ],
    ['1 order packed, for the courier', 'Packed and not shipped yet. The oldest first.'],
    [
      '1 delivered order whose cash has not come',
      '₹1 that the courier collected at the door. The oldest first.',
    ],
  ])
})

// W6
it('says when the orders could not be counted, with the reference, and shows no number', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', SUMMARY, 'service_unavailable', 503)

  await showOrders()

  expect(screen.getByRole('alert').textContent).toContain('We could not count the orders just now.')
  // What the API's answer means, never the sentence for a mistake of our own.
  expect(screen.getByRole('alert').textContent).toContain(
    explain(new ApiError({ code: 'service_unavailable', status: 503, requestId: null })),
  )
  expect(screen.getByRole('alert').textContent).not.toContain(GENERAL)
  expect(screen.getByText('request-1')).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.queryAllByRole('link')).toEqual([])
  expect(document.body.textContent).not.toMatch(/\d+ orders?|₹/)
  // A failure of the API on our side is written down for us.
  expect(console.error).toHaveBeenCalled()
})

// W7
it('shows the orders of each period with their value, and the same orders by where each stands now', async () => {
  standInApi().answers('get', SUMMARY, DAY)

  await showPlaced()

  const today = tile('Today')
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
  expect(
    screen.getByText(/as each was placed. Orders that are not paid yet, or were cancelled/),
  ).toBeTruthy()

  const week = tile('The last 7 days')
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
  // No number is called revenue (#423).
  expect(document.body.textContent).not.toMatch(/revenue|income|earn/i)
})

// W7
it('says so when nothing was placed, and shows no zero as a number', async () => {
  standInApi().answers('get', SUMMARY, NOTHING)

  await showPlaced()

  expect(tile('Today').getByText('No order was placed today.')).toBeTruthy()
  expect(tile('The last 7 days').getByText('No order was placed in these seven days.')).toBeTruthy()
  expect(screen.queryAllByRole('link')).toEqual([])
  expect(screen.queryAllByRole('table')).toEqual([])
})

// W6
it('says only that something went wrong when our own code fails, and writes it down for us', async () => {
  const error = vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.answers('get', LIMIT, { units: 3, version: 0 })
  api.answers('get', ON_SALE, { items: [ON_SALE_ITEM('1')], nextCursor: null })
  // Inventory leaves the version out of its answer, which /admin/low-stock refuses too.
  api.answers('get', STOCK, { items: [] })

  await showStock()

  expect(screen.getByRole('alert').textContent).toContain(
    'We could not count the stock just now. Something went wrong on our side.',
  )
  expect(screen.queryByText(/Reference/)).toBeNull()
  expect(error).toHaveBeenCalled()
})

// W8
it('counts the versions that run low as /admin/low-stock does, and links there', async () => {
  shopWith([0, 5, 3, 1, 0, 9, 4])

  await showStock()

  expect(linesOf()).toEqual([
    [
      '4 versions run low',
      '/admin/low-stock',
      '2 versions are out of stock, and 2 more run low. A version runs low when 3 or fewer can still be sold.',
    ],
  ])
})

// W8
it.each([
  [[], 'Nothing is on sale yet.'],
  [[4, 9], 'A version runs low when 3 or fewer can still be sold.'],
])('says why nothing is low (%j)', async (available, sentence) => {
  shopWith(available)

  await showStock()

  expect(linesOf()).toEqual([['0 versions run low', '/admin/low-stock', sentence]])
})

// W8
it('counts with the limit that admins set, also none', async () => {
  shopWith([0, 1], 0)

  await showStock()

  expect(linesOf()).toEqual([
    [
      '1 version runs low',
      '/admin/low-stock',
      'One version is out of stock. A version runs low when none can still be sold.',
    ],
  ])
})

// W8
it('asks as /admin/low-stock asks: once for the limit, and twice for each hundred versions', async () => {
  const few = shopWith([1, 2])
  await showStock()
  expect(few.calls).toEqual([`GET ${LIMIT}`, `GET ${ON_SALE}?size=100`, `GET ${STOCK}?sku=1&sku=2`])
  cleanup()

  const more = shopWith(Array.from({ length: 150 }, () => 7))
  await showStock()
  expect(more.calls.length).toBe(1 + 2 * 2)
})

// W8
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

  const [line] = linesOf()
  expect(line!.slice(0, 2)).toEqual(['1 version runs low', '/admin/low-stock'])
  expect(line![2]).toContain(
    'Only the first 5,000 versions on sale were looked at, so more may run low.',
  )
})

// W6
it('says when the stock could not be counted, with the reference', async () => {
  const api = standInApi()
  api.refuses('get', LIMIT, 'service_unavailable', 503)
  vi.spyOn(console, 'error').mockImplementation(() => {})

  await showStock()

  expect(screen.getByRole('alert').textContent).toContain('We could not count the stock just now.')
  expect(screen.getByText('request-1')).toBeTruthy()
  expect(screen.queryAllByRole('link')).toEqual([])
})

// W3
it('shows boxes as large as the lines while they come, and says what comes', () => {
  render(
    <>
      <ul>
        <LinesLoading what="Counting the orders" lines={3} />
        <LinesLoading what="Counting the stock" lines={1} />
      </ul>
      <PlacedLoading />
    </>,
  )

  expect(screen.getAllByRole('status').map((status) => status.textContent)).toEqual([
    'Counting the orders',
    'Counting the stock',
    'Counting the orders placed',
  ])
  expect(screen.getAllByRole('listitem')).toHaveLength(4)
  expect(document.querySelectorAll('.animate-pulse')).toHaveLength(4 * 3 + 2)
})
