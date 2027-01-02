// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, onTestFinished, vi } from 'vitest'
import { standInApi } from '@/test/api'
import type { OrderStatus } from '@/lib/orders'
import { SHOP_NAME } from '@/lib/shop'
import type { AdminOrder } from '../../words'
import SlipPage, { metadata } from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({}),
}))

afterEach(cleanup)

const ORDER = '/api/v1/admin/orders/{number}'
const SELLER = '/api/v1/seller'

/**
 * Confirmed, to be packed, in cash with a coupon: an answer full of money, so that the tests see none of it on the
 * slip. Two lines, one without choices, to an address with every line.
 */
const CONFIRMED = {
  number: 'PK2612-00042',
  placedAt: '2026-12-30T05:12:00Z',
  status: 'CONFIRMED',
  paymentMethod: 'CASH_ON_DELIVERY',
  paymentStatus: 'COD_PENDING',
  shopperId: 'priya',
  lines: [
    {
      name: 'Galaxy A56',
      brand: 'Samsung',
      choices: 'Black, 256 GB',
      picture: {
        alt: 'Galaxy A56 from the front',
        files: [{ address: 'https://media.example/a56-320.jpg', width: 320, height: 320 }],
      },
      quantity: 2,
      unitPricePaise: 2_999_900,
      amountPaise: 5_999_800,
    },
    {
      name: 'Clear Case',
      brand: 'Spigen',
      // A product without choices.
      choices: '',
      picture: null,
      quantity: 1,
      unitPricePaise: 99_900,
      amountPaise: 99_900,
    },
  ],
  units: 3,
  goodsPaise: 6_099_700,
  couponCode: 'DIWALI10',
  discountPaise: 500_000,
  deliveryFeePaise: 7_900,
  cashFeePaise: 4_900,
  totalPaise: 5_612_500,
  supply: 'WITHIN_STATE',
  cgstPaise: 428_070,
  sgstPaise: 428_070,
  igstPaise: 0,
  deliverTo: {
    name: 'Priya Sharma',
    phone: '9876543210',
    line1: 'Flat 4B, Lotus Apartments',
    line2: 'Gomti Nagar',
    landmark: 'Near the park',
    city: 'Lucknow',
    state: 'UTTAR_PRADESH',
    pincode: '226010',
    district: 'Lucknow',
  },
  fewestDays: 2,
  mostDays: 4,
  history: [
    {
      from: null,
      to: 'CONFIRMED',
      by: 'SHOPPER',
      byId: 'priya',
      note: null,
      reason: null,
      at: '2026-12-30T05:12:00Z',
    },
  ],
  payments: [],
  refunds: [],
  allowedMoves: ['PACKED', 'CANCELLED'],
  refundIfCancelledPaise: 0,
  invoiceNumber: null,
  shipRequest: null,
  shipment: null,
  mayRecordCash: false,
  cashCollection: null,
  returnLastDay: null,
  returnWindowOpen: false,
  returnAsked: null,
  mayRecordPayback: false,
  trackingCorrections: [],
} satisfies AdminOrder

/** Returned, with the same items on their way again: it has an invoice and a credit note, whose numbers stay away. */
const REPLACING = {
  ...CONFIRMED,
  status: 'REPLACEMENT_DUE',
  paymentStatus: 'COD_COLLECTED',
  invoiceNumber: 'PK/26-27/000123',
  creditNoteNumber: 'PK/CN/26-27/000007',
  allowedMoves: ['REPLACEMENT_SHIPPED'],
} satisfies AdminOrder

const WHO_SELLS = {
  legalName: 'Sample Traders',
  gstin: '09AAAAA0000A1Z0',
  address: {
    line1: '1 Example Road',
    line2: null,
    city: 'Sample Town',
    pincode: '226001',
    state: 'UTTAR_PRADESH',
  },
  customerCare: { email: 'care@example.com', phone: '9123456780' },
  grievanceOfficer: {
    name: 'Asha Example',
    designation: 'Proprietor',
    email: 'grievance@example.com',
    phone: '9123456781',
  },
} as const

const show = async () =>
  SlipPage({
    params: Promise.resolve({ number: 'PK2612-00042' }),
    searchParams: Promise.resolve({}),
  })

function shopWith(order: AdminOrder, seller: typeof WHO_SELLS | null = WHO_SELLS) {
  const api = standInApi()
  api.answers('get', ORDER, order)
  api.answers('get', SELLER, { seller })
  return api
}

const slip = () => within(screen.getByRole('region', { name: 'The slip' }))
const rows = () =>
  slip()
    .getAllByRole('row')
    .map((row) => [...row.querySelectorAll('th, td')].map((cell) => cell.textContent))

// W1 of docs/design/test/issue-454-packing-slip.md
it('names the shop, the order and its day, where it goes, and what goes in the box with how many', async () => {
  shopWith(CONFIRMED)

  render(await show())

  expect(slip().getByText(SHOP_NAME)).toBeTruthy()
  expect(slip().getByText('Packing slip')).toBeTruthy()
  expect(slip().queryByText('of the replacement')).toBeNull()
  expect(slip().getByText('Order PK2612-00042')).toBeTruthy()
  expect(slip().getByText('Placed 30 December 2026')).toBeTruthy()
  const address = screen.getByRole('heading', { name: 'Deliver to' }).nextElementSibling!
  expect([...address.children].map((line) => line.textContent)).toEqual([
    'Priya Sharma',
    'Flat 4B, Lotus Apartments',
    'Gomti Nagar',
    'Near the park',
    'Lucknow 226010',
    'Uttar Pradesh',
    'Phone 98765 43210',
  ])
  const table = slip().getByRole('table', { name: 'What goes in the box' })
  expect(table).toBeTruthy()
  expect(rows()).toEqual([
    ['Packed', 'Product', 'How many'],
    ['', 'SamsungGalaxy A56, Black, 256 GB', '2'],
    ['', 'SpigenClear Case', '1'],
  ])
  expect(slip().getByText('3 items')).toBeTruthy()
  // A square to tick with a pen, which a screen reader does not hear.
  const box = table.querySelector('tbody td span')!
  expect(box.getAttribute('aria-hidden')).toBe('true')
  expect(box.textContent).toBe('')
  expect(box.getAttribute('class')).toContain('border-2 border-foreground')
  expect(slip().getByText('Samsung').className).toContain('uppercase')
  expect(
    slip().getByText(
      'Something missing? Write to care@example.com or call 91234 56780, with the order number.',
    ),
  ).toBeTruthy()
})

// W2
it('never shows a price, a total, a tax, the way to pay, a number of a paper or a picture', async () => {
  shopWith(REPLACING)

  render(await show())

  const page = document.body
  expect(page.textContent).toContain('Galaxy A56')
  for (const money of ['₹', 'Rs', '29,999', '2999900', '59,998', '60,997', '56,125', '5,000'])
    expect(page.innerHTML).not.toContain(money)
  for (const paper of ['DIWALI10', 'PK/26-27/000123', 'PK/CN/26-27/000007', '09AAAAA0000A1Z0'])
    expect(page.innerHTML).not.toContain(paper)
  expect(page.textContent).not.toMatch(
    /total|gst|tax|discount|coupon|fee|cash|paid|\bpay|online|refund|price of|amount|mrp/i,
  )
  // The slip itself is what the shopper reads: it names no paper either, and no way back to the shop's pages.
  expect(slip().queryByText(/invoice|challan|credit note/i)).toBeNull()
  expect(slip().queryAllByRole('link')).toEqual([])
  expect(page.querySelectorAll('img')).toHaveLength(0)
  expect(page.textContent).not.toContain('grievance@example.com')
  // The tab too.
  expect(metadata.title).toBe('Packing slip')
  expect(metadata.description).not.toMatch(/₹|price|total|gst/i)
})

// W3
it('prints with its button, and keeps everything above the slip off paper', async () => {
  shopWith(CONFIRMED)
  const print = vi.fn()
  vi.stubGlobal('print', print)
  onTestFinished(() => void vi.unstubAllGlobals())

  render(await show())

  const crumbs = within(screen.getByRole('navigation', { name: 'Where you are' }))
  expect(crumbs.getByRole('link', { name: 'Orders' }).getAttribute('href')).toBe('/admin/orders')
  expect(crumbs.getByRole('link', { name: 'Order PK2612-00042' }).getAttribute('href')).toBe(
    '/admin/orders/PK2612-00042',
  )
  const title = screen.getByRole('heading', { level: 1 })
  expect(title.textContent).toBe('Packing slip')
  expect(
    screen.getByText(
      'What goes in the box of order PK2612-00042, and where it goes. It shows no price.',
    ),
  ).toBeTruthy()
  expect(screen.getAllByRole('listitem').map((step) => step.textContent)).toEqual(
    expect.arrayContaining([
      'Tick each line as it goes into the box, and put the slip in with it.',
      "The invoice is made when you ship the order: print it then from the order's page, and put it with the parcel.",
    ]),
  )
  expect(screen.getByRole('link', { name: 'Back to the order' }).getAttribute('href')).toBe(
    '/admin/orders/PK2612-00042',
  )
  expect(
    screen.getByText("This button needs JavaScript: print the page from your browser's menu.")
      .className,
  ).toContain('hidden text-sm text-muted-foreground noscript:block')

  await userEvent.click(screen.getByRole('button', { name: 'Print it' }))
  expect(print).toHaveBeenCalledTimes(1)

  // Everything but the slip stays on the screen.
  const top = title.closest('.print\\:hidden')!
  expect(top.contains(screen.getByRole('button', { name: 'Print it' }))).toBe(true)
  expect(top.contains(screen.getByRole('link', { name: 'Back to the order' }))).toBe(true)
  const sheet = screen.getByRole('region', { name: 'The slip' })
  expect(sheet.closest('.print\\:hidden')).toBeNull()
  expect(sheet.className).toContain(
    'print:max-w-none print:rounded-none print:border-0 print:p-0 print:shadow-none',
  )
  expect(sheet.parentElement!.className).toContain('print:max-w-none print:p-0')
})

// W4
it.each<[OrderStatus, AdminOrder['allowedMoves']]>([
  ['REPLACEMENT_DUE', ['REPLACEMENT_SHIPPED']],
  ['REPLACEMENT_SHIPPED', ['REPLACED']],
  ['REPLACED', []],
])(
  'has the slip of the replacement while the order is %s, with the same lines',
  async (status, allowedMoves) => {
    shopWith({ ...REPLACING, status, allowedMoves })

    render(await show())

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe(
      'Packing slip of the replacement',
    )
    expect(slip().getByText('of the replacement')).toBeTruthy()
    expect(rows().slice(1)).toEqual([
      ['', 'SamsungGalaxy A56, Black, 256 GB', '2'],
      ['', 'SpigenClear Case', '1'],
    ])
    expect(slip().getByText('3 items')).toBeTruthy()
    expect(
      screen.getByText(
        "The delivery challan is made when you ship the replacement: print it then from the order's page, and put it with the parcel.",
      ),
    ).toBeTruthy()
    expect(screen.queryByText(/The invoice is made/)).toBeNull()
  },
)

// W4
it.each<[OrderStatus, AdminOrder['allowedMoves']]>([
  ['PACKED', ['SHIPPED', 'CANCELLED']],
  ['SHIPPED', ['DELIVERED', 'RTO']],
  ['DELIVERED', ['RETURN_REQUESTED']],
  ['RTO', []],
  ['RETURN_REQUESTED', ['RETURNED', 'DELIVERED']],
  ['RETURNED', []],
])(
  'still has the slip of the sale once the order is %s, to print again',
  async (status, allowedMoves) => {
    shopWith({ ...CONFIRMED, status, allowedMoves })

    render(await show())

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Packing slip')
    expect(rows()).toHaveLength(3)
  },
)

// W5
it.each<[OrderStatus, string]>([
  [
    'PENDING_PAYMENT',
    'This order waits for its payment, so nothing is packed yet. Its packing slip is here once it is paid.',
  ],
  ['CANCELLED', 'This order was cancelled, so nothing goes out and it has no packing slip.'],
])('has no slip while the order is %s, and says why', async (status, why) => {
  // Who sells is never asked: the stand-in refuses a call that it was not told of.
  standInApi().answers('get', ORDER, {
    ...CONFIRMED,
    status,
    allowedMoves: status === 'CANCELLED' ? [] : ['CANCELLED'],
  })

  render(await show())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Packing slip')
  expect(screen.getByText(why)).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'The slip' })).toBeNull()
  expect(screen.queryByRole('button')).toBeNull()
  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.getByRole('link', { name: 'Back to the order' }).getAttribute('href')).toBe(
    '/admin/orders/PK2612-00042',
  )
})

// W6
it('is whole without who sells, while admins have not typed it in', async () => {
  shopWith(CONFIRMED, null)

  render(await show())

  expect(rows()).toHaveLength(3)
  expect(screen.queryByText(/Something missing/)).toBeNull()
})

// W6
it('is whole when who sells cannot be read, and writes the problem down', async () => {
  const api = standInApi()
  api.answers('get', ORDER, CONFIRMED)
  api.refuses('get', SELLER, 'internal_error', 500)
  const log = vi.spyOn(console, 'error').mockImplementation(() => {})
  onTestFinished(() => log.mockRestore())

  render(await show())

  expect(rows()).toHaveLength(3)
  expect(screen.queryByText(/Something missing/)).toBeNull()
  expect(log).toHaveBeenCalled()
})

// W7
it.each([
  ['unauthenticated', 401, ';/login?next=%2Fadmin%2Forders%2FPK2612-00042%2Fpacking-slip;'],
  ['totp_required', 403, ';/login/code?next=%2Fadmin%2Forders%2FPK2612-00042%2Fpacking-slip;'],
  ['forbidden', 403, 'NEXT_HTTP_ERROR_FALLBACK;404'],
  ['order_not_found', 404, 'NEXT_HTTP_ERROR_FALLBACK;404'],
] as const)('leads whoever gets %s to where they belong', async (code, status, elsewhere) => {
  standInApi().refuses('get', ORDER, code, status)

  await expect(async () => render(await show())).rejects.toMatchObject({
    digest: expect.stringContaining(elsewhere) as string,
  })
})

// W7
it('says so when the API does not answer, with nothing to print', async () => {
  standInApi().refuses('get', ORDER, 'service_unavailable', 503)
  const log = vi.spyOn(console, 'error').mockImplementation(() => {})
  onTestFinished(() => log.mockRestore())

  render(await show())

  expect(screen.getByText('Reference:')).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'The slip' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Print it' })).toBeNull()
})

// W8
it('draws the paper as A4, and keeps a line of the box on one sheet', async () => {
  shopWith(CONFIRMED)

  render(await show())

  const css = readFileSync('src/styles/globals.css', 'utf8')
  expect(css).toMatch(/@page \{\n {2}size: A4;\n {2}margin: 12mm;\n\}/)
  for (const row of slip().getAllByRole('row').slice(1))
    expect(row.className).toContain('break-inside-avoid')
  // Ink on white, so it prints the same without colour.
  expect(screen.getByRole('region', { name: 'The slip' }).className).toContain(
    'bg-card p-5 text-card-foreground',
  )
})
