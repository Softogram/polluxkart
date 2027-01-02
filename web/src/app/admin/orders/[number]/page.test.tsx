// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import type { AdminOrder } from '../words'
import OrderPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/orders/PK2612-00042',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const ORDER = '/api/v1/admin/orders/{number}'
const NAMES = '/api/v1/admin/users/names'

/** Paid in cash with a coupon, packed and shipped by an admin, and delivered, as the courier told the shop. */
const DELIVERED = {
  number: 'PK2612-00042',
  placedAt: '2026-12-22T09:30:00Z',
  status: 'DELIVERED',
  paymentMethod: 'CASH_ON_DELIVERY',
  paymentStatus: 'COD_COLLECTED',
  shopperId: 'priya',
  lines: [
    {
      name: 'Galaxy A56',
      brand: 'Samsung',
      choices: 'Black',
      picture: null,
      quantity: 2,
      unitPricePaise: 2_999_900,
      amountPaise: 5_999_800,
    },
    {
      name: 'Clear Case',
      brand: 'Spigen',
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
  discountPaise: 100_000,
  deliveryFeePaise: 0,
  cashFeePaise: 4_900,
  totalPaise: 6_004_600,
  supply: 'WITHIN_STATE',
  cgstPaise: 457_976,
  sgstPaise: 457_975,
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
    step(null, 'CONFIRMED', 'SHOPPER', 'priya', null, '2026-12-22T09:30:00Z'),
    step(
      'CONFIRMED',
      'PACKED',
      'ADMIN',
      'ramesh',
      'Packed with a spare charger',
      '2026-12-22T11:00:00Z',
    ),
    step('PACKED', 'SHIPPED', 'ADMIN', 'ramesh', null, '2026-12-22T13:15:00Z'),
    step(
      'SHIPPED',
      'DELIVERED',
      'SYSTEM',
      null,
      'Delivered, said the courier',
      '2026-12-23T08:00:00Z',
    ),
  ],
  payments: [],
  refunds: [],
  allowedMoves: [],
  refundIfCancelledPaise: null,
  invoiceNumber: 'PK/26-27/000123',
  shipRequest: null,
  shipment: {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 123',
    trackingLink: 'https://courier.example/track/AWB%20123',
    shippedAt: '2026-12-22T13:15:00Z',
  },
  mayRecordCash: false,
  cashCollection: null,
  // Delivered on 23 December, in India, and its seven days are over (#151).
  returnLastDay: '2026-12-30',
  returnWindowOpen: false,
  returnAsked: null,
  // Not returned, so no cash is owed (#402).
  mayRecordPayback: false,
  // No tracking number was corrected (#453).
  trackingCorrections: [],
} satisfies AdminOrder

/** Who recorded the cash of the delivered order, as the API says it (#150). */
const RECORDED = { collectedBy: 'ramesh', collectedAt: '2026-12-24T06:30:00Z' }

const COURIERS = '/api/v1/admin/shipping/couriers'
const SWIFT = {
  id: 'swift',
  name: 'Swift Couriers',
  status: 'OFFERED' as const,
  version: 0,
  trackingPage: null,
}
const OLD_POST = {
  id: 'old',
  name: 'Old Post',
  status: 'HIDDEN' as const,
  version: 3,
  trackingPage: null,
}

/** The same order, packed and not shipped yet: its cash is still to be collected. */
const PACKED = {
  ...DELIVERED,
  status: 'PACKED',
  paymentStatus: 'COD_PENDING',
  history: DELIVERED.history.slice(0, 2),
  allowedMoves: ['SHIPPED', 'CANCELLED'],
  refundIfCancelledPaise: 0,
  invoiceNumber: null,
  shipment: null,
  cashCollection: null,
} satisfies AdminOrder

type Step = AdminOrder['history'][number]

function step(
  from: Step['from'],
  to: Step['to'],
  by: Step['by'],
  byId: string | null,
  note: string | null,
  at: string,
  reason: Step['reason'] = null,
): Step {
  return { from, to, by, byId, note, reason, at }
}

const NAMED = {
  items: [
    { id: 'priya', name: 'Priya Sharma' },
    { id: 'ramesh', name: 'Ramesh Kumar' },
  ],
}

const open = async (number = 'PK2612-00042') =>
  render(
    await OrderPage({
      params: Promise.resolve({ number }),
      searchParams: Promise.resolve({}),
    }),
  )

/** Each term above the parts of the order, with what stands beside it. */
function details(): Record<string, string> {
  return Object.fromEntries(
    screen
      .getAllByRole('term')
      .filter((term) => term.closest('section') === null)
      .map((term) => [term.textContent, term.nextElementSibling?.textContent ?? '']),
  )
}

const part = (name: string) => screen.getByRole('region', { name })

// P10
it('shows everything to pack and send the order, and who did what to it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...DELIVERED, cashCollection: RECORDED })
  api.answers('get', NAMES, NAMED)

  await open()

  const heading = screen.getByRole('heading', { level: 1 })
  expect(heading.textContent).toBe('Order PK2612-00042')
  expect(heading.parentElement?.textContent).toContain('Delivered')
  expect(details()).toEqual({
    Placed: '22 December 2026 at 3:00 pm',
    // W9 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md
    Payment: 'Cash on Delivery, collectedRecorded by Ramesh Kumar, 24 December 2026 at 12:00 pm.',
    Promised: '2 to 4 days from the day of the order',
    Shopper: 'Priya Sharma',
    // B6 of docs/design/test/issue-156-invoice-pdf-download.md
    'GST invoice': 'PK/26-27/000123Download invoice',
  })
  expect(screen.getByRole('link', { name: 'Priya Sharma' }).getAttribute('href')).toBe(
    '/admin/users/priya',
  )
  expect(
    within(part('What was ordered'))
      .getAllByRole('listitem')
      .map((line) => line.textContent),
  ).toEqual([expect.stringContaining('Galaxy A56, Black'), expect.stringContaining('Clear Case')])
  const sums = within(part('What it costs'))
  expect(sums.getByText('Discount, coupon DIWALI10').nextElementSibling?.textContent).toBe(
    '-₹1,000',
  )
  expect(sums.getByText('Cash on Delivery fee').nextElementSibling?.textContent).toBe('₹49')
  const address = part('Deliver to').textContent
  for (const line of ['Priya Sharma', 'Flat 4B, Lotus Apartments', 'Gomti Nagar', '226010']) {
    expect(address).toContain(line)
  }
  expect(address).toContain('98765 43210')
  expect(
    within(part('What happened'))
      .getAllByRole('listitem')
      .map((item) => item.textContent),
  ).toEqual([
    'Placed by the shopper, 22 December 2026 at 3:00 pm',
    'Packed by Ramesh Kumar, 22 December 2026 at 4:30 pmPacked with a spare charger',
    'Shipped by Ramesh Kumar, 22 December 2026 at 6:45 pm',
    'Delivered by the shop, 23 December 2026 at 1:30 pmDelivered, said the courier',
  ])
  expect(
    screen.getByRole('link', { name: 'Everything done to this order' }).getAttribute('href'),
  ).toBe('/admin/audit?subject=PK2612-00042')
  expect(screen.getByRole('link', { name: 'Back to the orders' }).getAttribute('href')).toBe(
    '/admin/orders',
  )
  // The names of the shopper and of every admin, also the one who recorded the cash, each once, with one call.
  expect(api.calls).toEqual([
    'GET /api/v1/admin/orders/PK2612-00042',
    `GET ${NAMES}?id=priya&id=ramesh`,
  ])
})

// W6 of docs/design/test/issue-149-pack-and-ship.md
it("shows the parcel of an order that left, with the courier's page of it in a new tab", async () => {
  const api = standInApi()
  api.answers('get', ORDER, DELIVERED)
  api.answers('get', NAMES, NAMED)

  await open()

  const parcel = within(part('The parcel'))
  // W10 of #150: the order was delivered, so its parcel was.
  expect(parcel.getByText('Delivered by Swift Couriers, tracking number AWB 123.')).toBeTruthy()
  const follow = parcel.getByRole('link', { name: 'Follow the parcel (opens in a new tab)' })
  expect(follow.getAttribute('href')).toBe('https://courier.example/track/AWB%20123')
  expect(follow.getAttribute('target')).toBe('_blank')
  expect(follow.getAttribute('rel')).toBe('noopener noreferrer')
  for (const button of [
    'Mark as packed',
    'Ship this order',
    'Finish shipping',
    'Cancel this order',
    'Mark as delivered',
    'Record the cash',
  ])
    expect(screen.queryByRole('button', { name: button })).toBeNull()
})

/** The same order, shipped: the courier has it, and its cash. */
const SHIPPED = {
  ...DELIVERED,
  status: 'SHIPPED',
  paymentStatus: 'COD_PENDING',
  history: DELIVERED.history.slice(0, 3),
  allowedMoves: ['DELIVERED', 'RTO'],
  cashCollection: null,
} satisfies AdminOrder

// W1 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md
it('offers to mark a shipped order delivered, and its parcel is on its way', async () => {
  const api = standInApi()
  api.answers('get', ORDER, SHIPPED)
  api.answers('get', NAMES, NAMED)

  await open()

  // W1 of #152: a parcel that comes back is recorded beside it.
  // The next step first, then the other steps, and the papers at the side (#424).
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Mark as delivered',
    'Record as come back',
    'Download invoice',
  ])
  expect(
    within(part('The parcel')).getByText(
      'On its way with Swift Couriers, tracking number AWB 123.',
    ),
  ).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'What came back' })).toBeNull()
  expect(api.calls).toEqual([
    'GET /api/v1/admin/orders/PK2612-00042',
    `GET ${NAMES}?id=priya&id=ramesh`,
  ])
})

/** The same order in cash, shipped, and brought back by the courier: one phone of two was written off (#152). */
const CAME_BACK = {
  ...SHIPPED,
  status: 'RTO',
  history: [
    ...SHIPPED.history,
    step(
      'SHIPPED',
      'RTO',
      'ADMIN',
      'ramesh',
      'The box of one phone was crushed.',
      '2026-12-24T10:00:00Z',
    ),
  ],
  allowedMoves: [],
  refundIfSentBackPaise: null,
  sentBack: [
    { unitsBack: 1, unitsWrittenOff: 1 },
    { unitsBack: 1, unitsWrittenOff: 0 },
  ],
  creditNoteNumber: 'CN/26-27/000012',
} satisfies AdminOrder

// W7 of docs/design/test/issue-152-returned-to-origin.md
it('shows what came back of a parcel that came back, the credit note beside the invoice, and nothing to collect', async () => {
  const api = standInApi()
  api.answers('get', ORDER, CAME_BACK)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(
    within(part('The parcel')).getByText('Came back with Swift Couriers, tracking number AWB 123.'),
  ).toBeTruthy()
  expect(
    within(part('What came back'))
      .getAllByRole('listitem')
      .map((line) => line.textContent),
  ).toEqual(['Galaxy A56, Black: 1 back on sale, 1 written off', 'Clear Case: 1 back on sale'])
  expect(details()['GST invoice']).toContain('PK/26-27/000123, taken back by CN/26-27/000012')
  expect(details()['Payment']).toBe('Cash on Delivery, nothing to collect: the parcel came back.')
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Download invoice',
    'Download credit note',
  ])
  expect(within(part('What happened')).getByText('The box of one phone was crushed.')).toBeTruthy()
  expect(api.calls).toEqual([
    'GET /api/v1/admin/orders/PK2612-00042',
    `GET ${NAMES}?id=priya&id=ramesh`,
  ])
})

// W6 and W9 of #150
it('offers to record the cash of a delivered order in cash, which is to come from the courier', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    paymentStatus: 'COD_PENDING',
    mayRecordCash: true,
    cashCollection: null,
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Record the cash',
    'Download invoice',
  ])
  expect(details().Payment).toBe('Cash on Delivery, ₹60,046 to come from the courier')
})

it('names an admin who recorded the cash and whose account was deleted', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    cashCollection: { ...RECORDED, collectedBy: 'gone' },
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(details().Payment).toBe(
    'Cash on Delivery, collectedRecorded by an admin whose account was deleted, 24 December 2026 at 12:00 pm.',
  )
  expect(api.calls).toContain(`GET ${NAMES}?id=priya&id=ramesh&id=gone`)
})

// W1 and W2
it('offers to pack a confirmed order and to cancel it, and reads no courier', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...PACKED,
    status: 'CONFIRMED',
    history: DELIVERED.history.slice(0, 1),
    allowedMoves: ['PACKED', 'CANCELLED'],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Mark as packed',
    'Cancel this order',
  ])
  expect(screen.queryByRole('region', { name: 'The parcel' })).toBeNull()
  expect(api.calls.filter((call) => call.includes(COURIERS))).toEqual([])
})

it('offers to ship a packed order with the couriers that the shop offers, and to cancel it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, PACKED)
  api.answers('get', NAMES, NAMED)
  api.answers('get', COURIERS, { items: [SWIFT, OLD_POST] })

  await open()

  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Ship this order',
    'Cancel this order',
  ])
  expect(api.calls).toContain(`GET ${COURIERS}`)
})

// W4
it('says how a shipping that did not finish began, naming its courier, and offers only to finish it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...PACKED,
    allowedMoves: ['SHIPPED'],
    refundIfCancelledPaise: null,
    shipRequest: {
      courierId: 'old',
      trackingNumber: 'OP-77',
      askedBy: 'ramesh',
      askedAt: '2026-12-22T13:15:00Z',
    },
  })
  api.answers('get', NAMES, NAMED)
  api.answers('get', COURIERS, { items: [SWIFT, OLD_POST] })

  await open()

  expect(
    screen.getByText(
      'Shipping began 22 December 2026 at 6:45 pm with Old Post, tracking number OP-77, and did not' +
        ' finish. Finish it to issue the invoice and email the shopper.',
    ),
  ).toBeTruthy()
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Finish shipping',
  ])
})

it('names the cash to collect while the parcel is still to come', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    status: 'SHIPPED',
    paymentStatus: 'COD_PENDING',
    history: DELIVERED.history.slice(0, 3),
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(details().Payment).toBe('Cash on Delivery, ₹60,046 to collect')
})

// W25 of #139
it('shows no payments of an order that was never paid online', async () => {
  const api = standInApi()
  api.answers('get', ORDER, DELIVERED)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.queryByRole('region', { name: 'Payments' })).toBeNull()
})

// W25 of #139
it('shows every attempt to pay with its ids, and warns of one that does not fit the order', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    paymentMethod: 'ONLINE',
    paymentStatus: 'CAPTURED',
    payments: [
      {
        attempt: 1,
        status: 'MISMATCHED',
        amountPaise: 6_004_600,
        startedAt: '2026-12-22T09:30:00Z',
        razorpayOrderId: 'order_Qs9vE2kXb1T0aZ',
        razorpayPaymentId: 'pay_Qs9vE2kXb1T0aY',
        capturedAt: null,
        mismatch: {
          kind: 'AMOUNT',
          takenPaise: 6_004_599,
          currency: 'INR',
          at: '2026-12-22T09:32:00Z',
        },
      },
      {
        attempt: 2,
        status: 'CAPTURED',
        amountPaise: 6_004_600,
        startedAt: '2026-12-22T09:33:00Z',
        razorpayOrderId: 'order_Qs9vE2kXb1T0aX',
        razorpayPaymentId: 'pay_Qs9vE2kXb1T0aW',
        capturedAt: '2026-12-22T09:35:00Z',
        mismatch: null,
      },
      {
        attempt: 3,
        status: 'NOT_CREATED',
        amountPaise: 6_004_600,
        startedAt: '2026-12-22T09:36:00Z',
        razorpayOrderId: null,
        razorpayPaymentId: null,
        capturedAt: null,
        mismatch: null,
      },
    ],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(
    within(part('Payments'))
      .getAllByRole('listitem')
      .map((item) => [...item.children].map((line) => line.textContent)),
  ).toEqual([
    [
      'A payment that does not fit this order ₹60,046, started 22 December 2026 at 3:00 pm',
      'Razorpay has a payment of ₹60,045.99, and this order costs ₹60,046. Seen 22 December 2026 at 3:02 pm.',
      'Order at Razorpay: order_Qs9vE2kXb1T0aZ',
      'Payment at Razorpay: pay_Qs9vE2kXb1T0aY',
    ],
    [
      'Paid ₹60,046, started 22 December 2026 at 3:03 pm, paid 22 December 2026 at 3:05 pm',
      'Order at Razorpay: order_Qs9vE2kXb1T0aX',
      'Payment at Razorpay: pay_Qs9vE2kXb1T0aW',
    ],
    ['Could not be started at Razorpay ₹60,046, started 22 December 2026 at 3:06 pm'],
  ])
})

// R10 of #145
it('shows every refund with its reason, its moments and its id at Razorpay', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    status: 'CANCELLED',
    paymentMethod: 'ONLINE',
    paymentStatus: 'REFUND_PENDING',
    refunds: [
      {
        attempt: 1,
        amountPaise: 4_000_000,
        reason: 'CANCELLED',
        status: 'PROCESSED',
        requestedAt: '2026-12-23T09:30:00Z',
        razorpayRefundId: 'rfnd_RefundOfShop01',
        endedAt: '2026-12-23T09:31:00Z',
      },
      {
        attempt: 1,
        amountPaise: 2_004_600,
        reason: 'CANCELLED',
        status: 'REQUESTED',
        requestedAt: '2026-12-23T09:40:00Z',
        razorpayRefundId: null,
        endedAt: null,
      },
      {
        attempt: 2,
        amountPaise: 6_004_600,
        reason: 'PAID_TWICE',
        status: 'FAILED',
        requestedAt: '2026-12-23T09:50:00Z',
        razorpayRefundId: 'rfnd_RefundOfShop02',
        endedAt: '2026-12-23T10:00:00Z',
      },
    ],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(
    within(part('Refunds'))
      .getAllByRole('listitem')
      .map((item) => [...item.children].map((line) => line.textContent)),
  ).toEqual([
    [
      'Sent back to the shopper ₹40,000 of payment 1, because the order was cancelled',
      'Asked 23 December 2026 at 3:00 pm, ended 23 December 2026 at 3:01 pm',
      'Refund at Razorpay: rfnd_RefundOfShop01',
    ],
    [
      'Being asked of Razorpay ₹20,046 of payment 1, because the order was cancelled',
      'Asked 23 December 2026 at 3:10 pm',
    ],
    [
      'Failed at Razorpay: give it back in its dashboard ₹60,046 of payment 2, because the order was paid twice',
      'Asked 23 December 2026 at 3:20 pm, ended 23 December 2026 at 3:30 pm',
      'Refund at Razorpay: rfnd_RefundOfShop02',
    ],
  ])
  expect(details().Payment).toBe('Paid online, the refund has started')
})

// R10 of #145
it('shows no refunds of an order whose money never went back', async () => {
  const api = standInApi()
  api.answers('get', ORDER, DELIVERED)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.queryByRole('region', { name: 'Refunds' })).toBeNull()
})

// P11
it('names accounts that were deleted, without a link', async () => {
  const api = standInApi()
  api.answers('get', ORDER, DELIVERED)
  api.answers('get', NAMES, { items: [] })

  await open()

  expect(details().Shopper).toBe('An account that was deleted')
  expect(screen.queryByRole('link', { name: /account that was deleted/ })).toBeNull()
  expect(within(part('What happened')).getAllByRole('listitem')[1]?.textContent).toContain(
    'Packed by an admin whose account was deleted',
  )
})

it('shows no discount and no fee for cash that the order does not have', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    status: 'PENDING_PAYMENT',
    paymentMethod: 'ONLINE',
    paymentStatus: 'AWAITING',
    couponCode: null,
    discountPaise: 0,
    cashFeePaise: 0,
    totalPaise: 6_099_700,
    history: DELIVERED.history.slice(0, 1),
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(details().Payment).toBe('Online, not paid yet')
  const sums = part('What it costs').textContent
  expect(sums).not.toContain('Discount')
  expect(sums).not.toContain('Cash on Delivery fee')
  expect(api.calls).toEqual(['GET /api/v1/admin/orders/PK2612-00042', `GET ${NAMES}?id=priya`])
})

// P12
it('is not found for a number that no order has', async () => {
  standInApi().refuses('get', ORDER, 'order_not_found', 404)

  await expect(open('PK2612-00099')).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', ORDER, 'service_unavailable', 503)

  await open()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByText('Deliver to')).toBeNull()
})

// B6 of docs/design/test/issue-156-invoice-pdf-download.md
it('says nothing of an invoice before the order has one', async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...DELIVERED, invoiceNumber: null })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getByRole('main').textContent).not.toMatch(/invoice/i)
})

// P13
it('offers nothing to do yet: each move brings its own button with its ticket', async () => {
  const api = standInApi()
  api.answers('get', ORDER, DELIVERED)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(
    within(screen.getByRole('main'))
      .queryAllByRole('button')
      .map((button) => button.textContent),
  ).toEqual(['Download invoice'])
  expect(screen.getByRole('main').querySelector('form')).toBeNull()
})

// W1 of #153, and N4 of docs/design/test/issue-424-admin-orders-look.md
it('offers the cancel exactly while the API allows it, last, with what becomes of the money', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    status: 'CONFIRMED',
    paymentMethod: 'ONLINE',
    paymentStatus: 'CAPTURED',
    history: DELIVERED.history.slice(0, 1),
    allowedMoves: ['PACKED', 'CANCELLED'],
    refundIfCancelledPaise: 6_004_600,
  })
  api.answers('get', NAMES, NAMED)

  await open()

  // Before the button, the same words as its dialog.
  expect(part('If it must stop').querySelector('h2 + p')?.textContent).toBe(
    '₹60,046 goes back to the shopper, to the account or card that paid it.',
  )
  const cancel = within(part('If it must stop')).getByRole('button', { name: 'Cancel this order' })
  expect(screen.getAllByRole('button').at(-1)).toBe(cancel)
  expect(cancel.getAttribute('class')).not.toContain('bg-destructive')
})

it('offers no cancel of an order that the API says no admin may cancel now', async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...DELIVERED, allowedMoves: [] })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.queryByRole('button', { name: 'Cancel this order' })).toBeNull()
})

// W7 of #153
it("shows why an admin cancelled, in the reason's words, with the note under it", async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    status: 'CANCELLED',
    history: [
      ...DELIVERED.history.slice(0, 2),
      step(
        'PACKED',
        'CANCELLED',
        'ADMIN',
        'ramesh',
        'The box came crushed.',
        '2026-12-22T12:00:00Z',
        'OUT_OF_STOCK',
      ),
    ],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  const cancelled = within(part('What happened')).getAllByRole('listitem')[2]
  expect([...(cancelled?.children ?? [])].map((line) => line.textContent)).toEqual([
    'Cancelled by Ramesh Kumar, 22 December 2026 at 5:30 pm',
    'Why: Out of stock, or damaged',
    'The box came crushed.',
  ])
})

// W6 of docs/design/test/issue-151-returns.md
it('says until when a return may be asked for, and offers to record one exactly while the API allows it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    returnLastDay: '2027-01-09',
    returnWindowOpen: true,
    allowedMoves: ['RETURN_REQUESTED'],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  const section = screen.getByRole('region', { name: 'The return' })
  expect(section.textContent).toContain('A return may be asked for until 9 January 2027.')
  expect(
    within(part('Other steps')).getByRole('button', { name: 'Record a return asked for' }),
  ).toBeTruthy()
  expect(section.querySelector('button')).toBeNull()
  expect(screen.queryByRole('button', { name: 'Decline the return' })).toBeNull()
})

it('says that the time to ask for a return ended, and offers nothing for it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, DELIVERED)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getByRole('region', { name: 'The return' }).textContent).toContain(
    'The time to ask for a return ended on 30 December 2026.',
  )
  expect(screen.queryByRole('button', { name: 'Record a return asked for' })).toBeNull()
})

it('says when and why a return was asked for, with what the shopper said, and offers to decline it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    status: 'RETURN_REQUESTED',
    history: [
      ...DELIVERED.history,
      step(
        'DELIVERED',
        'RETURN_REQUESTED',
        'ADMIN',
        'ramesh',
        'She called: the screen was cracked',
        '2026-12-24T05:00:00Z',
      ),
    ],
    returnLastDay: '2026-12-30',
    returnWindowOpen: true,
    returnAsked: { reason: 'DAMAGED', askedAt: '2026-12-24T05:00:00Z' },
    allowedMoves: ['RETURNED', 'DELIVERED'],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getByRole('region', { name: 'The return' }).textContent).toContain(
    'Asked for on 24 December 2026: It arrived damaged.',
  )
  expect(screen.getByRole('button', { name: 'Decline the return' })).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Record a return asked for' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Mark as delivered' })).toBeNull()
  const happened = within(screen.getByRole('region', { name: 'What happened' }))
  expect(happened.getByText('She called: the screen was cracked')).toBeTruthy()
})

/** A return asked for of the delivered order in cash, whose cash is recorded (#401). */
const ASKED = {
  ...DELIVERED,
  status: 'RETURN_REQUESTED',
  history: [
    ...DELIVERED.history,
    step('DELIVERED', 'RETURN_REQUESTED', 'ADMIN', 'ramesh', null, '2026-12-24T05:00:00Z'),
  ],
  cashCollection: RECORDED,
  returnWindowOpen: true,
  returnAsked: { reason: 'DAMAGED', askedAt: '2026-12-24T05:00:00Z' },
  allowedMoves: ['RETURNED', 'REPLACEMENT_DUE', 'DELIVERED'],
  refundIfReturnedPaise: 6_004_700,
} satisfies AdminOrder

// W8 of docs/design/test/issue-401-accept-returns.md, and W9 of docs/design/test/issue-403-replacement.md
it('offers to accept or decline a return asked for, and records the cash of an order in cash first', async () => {
  const api = standInApi()
  api.answers('get', ORDER, ASKED)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Accept the return',
    'Send a replacement',
    'Decline the return',
    'Download invoice',
  ])
  expect(
    screen.queryByText('A return of an order paid in cash is accepted once its cash is recorded.'),
  ).toBeNull()
  cleanup()

  api.answers('get', ORDER, {
    ...ASKED,
    paymentStatus: 'COD_PENDING',
    cashCollection: null,
    mayRecordCash: true,
    allowedMoves: ['DELIVERED'],
    refundIfReturnedPaise: null,
  })
  await open()

  // The cash comes first: the next step says so.
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Record the cash',
    'Decline the return',
    'Download invoice',
  ])
  expect(within(part('Next step')).getByText('Record the cash from the courier')).toBeTruthy()
  expect(
    screen.getByText('A return of an order paid in cash is accepted once its cash is recorded.'),
  ).toBeTruthy()
})

// W9 of docs/design/test/issue-403-replacement.md
it('shows what came back of a return accepted with a replacement, the invoice alone, and the cash kept', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...ASKED,
    status: 'REPLACEMENT_DUE',
    history: [
      ...ASKED.history,
      step(
        'RETURN_REQUESTED',
        'REPLACEMENT_DUE',
        'ADMIN',
        'ramesh',
        'The screen of one phone is cracked.',
        '2026-12-26T10:00:00Z',
      ),
    ],
    returnAsked: null,
    returnWindowOpen: false,
    allowedMoves: [],
    refundIfReturnedPaise: null,
    returned: [
      { unitsBack: 1, unitsWrittenOff: 1 },
      { unitsBack: 0, unitsWrittenOff: 1 },
    ],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getByRole('heading', { level: 1 }).parentElement!.textContent).toContain(
    'Replacement coming',
  )
  expect(within(part('The return')).getByRole('paragraph').textContent).toBe(
    'Accepted with a replacement of the same item at no charge. It is held in stock, and waits to be shipped.',
  )
  expect(
    within(part('What came back'))
      .getAllByRole('listitem')
      .map((line) => line.textContent),
  ).toEqual([
    'Galaxy A56, Black: 1 back on sale, 1 written off',
    'Clear Case: None back on sale, 1 written off',
  ])
  expect(details()['GST invoice']).toContain('PK/26-27/000123')
  expect(details()['GST invoice']).not.toContain('taken back')
  expect(details()['Payment']).not.toContain('owed back')
  // Nothing to accept, decline, record or pay back: the replacement waits for its parcel (#435).
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Download invoice',
  ])
  expect(
    within(part('What happened')).getByText('The screen of one phone is cracked.'),
  ).toBeTruthy()
})

/** The order whose return was accepted with a replacement (#403), which waits for its parcel (#435). */
const DUE = {
  ...ASKED,
  status: 'REPLACEMENT_DUE',
  history: [
    ...ASKED.history,
    step('RETURN_REQUESTED', 'REPLACEMENT_DUE', 'ADMIN', 'ramesh', null, '2026-12-26T10:00:00Z'),
  ],
  returnAsked: null,
  returnWindowOpen: false,
  allowedMoves: ['REPLACEMENT_SHIPPED'],
  refundIfReturnedPaise: null,
} satisfies AdminOrder

/** Its replacement, shipped with a delivery challan under the same invoice, with a parcel of its own. */
const SHIPPED_AGAIN = {
  ...DUE,
  status: 'REPLACEMENT_SHIPPED',
  history: [
    ...DUE.history,
    step('REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'ADMIN', 'ramesh', null, '2026-12-27T10:00:00Z'),
  ],
  allowedMoves: ['REPLACED'],
  replacementShipRequest: {
    courierId: 'swift',
    trackingNumber: 'AWB 456',
    askedBy: 'ramesh',
    askedAt: '2026-12-27T10:00:00Z',
  },
  replacementShipment: {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 456',
    trackingLink: 'https://courier.example/track/AWB%20456',
    shippedAt: '2026-12-27T10:00:00Z',
  },
  challanNumber: 'DC/26-27/000001',
} satisfies AdminOrder

// W3 of docs/design/test/issue-435-ship-replacement.md
it('offers to ship the replacement with the couriers that the shop offers, and to nothing else', async () => {
  const api = standInApi()
  api.answers('get', ORDER, DUE)
  api.answers('get', NAMES, NAMED)
  api.answers('get', COURIERS, { items: [SWIFT, OLD_POST] })

  await open()

  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Ship the replacement',
    'Download invoice',
  ])
  expect(api.calls).toContain(`GET ${COURIERS}`)
  expect(screen.queryByRole('region', { name: 'The replacement' })).toBeNull()
  expect(details()['GST invoice']).not.toContain('challan')
})

it('says how a shipping of the replacement that did not finish began, and offers only to finish it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DUE,
    replacementShipRequest: {
      courierId: 'old',
      trackingNumber: 'OP-78',
      askedBy: 'ramesh',
      askedAt: '2026-12-27T10:00:00Z',
    },
  })
  api.answers('get', NAMES, NAMED)
  api.answers('get', COURIERS, { items: [SWIFT, OLD_POST] })

  await open()

  expect(
    screen.getByText(
      'Shipping of the replacement began 27 December 2026 at 3:30 pm with Old Post, tracking number' +
        ' OP-78, and did not finish. Finish it to issue the delivery challan and email the shopper.',
    ),
  ).toBeTruthy()
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Finish shipping',
    'Download invoice',
  ])
})

it('shows the challan under the invoice and both parcels, and offers to mark the replacement delivered', async () => {
  const api = standInApi()
  api.answers('get', ORDER, SHIPPED_AGAIN)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getByRole('heading', { level: 1 }).parentElement!.textContent).toContain(
    'Replacement shipped',
  )
  expect(details()['GST invoice']).toBe(
    'PK/26-27/000123Download invoiceThe replacement left with delivery challan DC/26-27/000001.Download delivery challan',
  )
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Mark the replacement as delivered',
    'Download invoice',
    'Download delivery challan',
  ])
  expect(
    within(part('The parcel')).getByText('Delivered by Swift Couriers, tracking number AWB 123.'),
  ).toBeTruthy()
  const replacement = within(part('The replacement'))
  expect(
    replacement.getByText('On its way with Swift Couriers, tracking number AWB 456.'),
  ).toBeTruthy()
  expect(
    replacement
      .getByRole('link', { name: 'Follow the replacement (opens in a new tab)' })
      .getAttribute('href'),
  ).toBe('https://courier.example/track/AWB%20456')
  expect(within(part('The return')).getByRole('paragraph').textContent).toBe(
    'Accepted with a replacement of the same item at no charge, which is on its way to the shopper.',
  )
  // Nothing is shipped twice: the couriers are not read once the replacement left.
  expect(api.calls).not.toContain(`GET ${COURIERS}`)
})

it('says that the replacement was delivered, and offers only the papers', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...SHIPPED_AGAIN,
    status: 'REPLACED',
    history: [
      ...SHIPPED_AGAIN.history,
      step('REPLACEMENT_SHIPPED', 'REPLACED', 'SYSTEM', null, null, '2026-12-28T10:00:00Z'),
    ],
    allowedMoves: [],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.getByRole('heading', { level: 1 }).parentElement!.textContent).toContain('Replaced')
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Download invoice',
    'Download delivery challan',
  ])
  expect(
    within(part('The replacement')).getByText(
      'Delivered by Swift Couriers, tracking number AWB 456.',
    ),
  ).toBeTruthy()
  expect(within(part('The return')).getByRole('paragraph').textContent).toBe(
    'Accepted with a replacement of the same item at no charge, which was delivered.',
  )
  expect(
    within(part('What happened'))
      .getAllByRole('listitem')
      .map((item) => item.textContent)
      .slice(-2),
  ).toEqual([
    'Replacement shipped by Ramesh Kumar, 27 December 2026 at 3:30 pm',
    'Replaced by the shop, 28 December 2026 at 3:30 pm',
  ])
})

it('shows what came back of a return accepted, the credit note beside the invoice, and the cash owed', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...ASKED,
    status: 'RETURNED',
    paymentStatus: 'REFUND_PENDING',
    history: [
      ...ASKED.history,
      step(
        'RETURN_REQUESTED',
        'RETURNED',
        'ADMIN',
        'ramesh',
        'The screen of one phone is cracked.',
        '2026-12-26T10:00:00Z',
      ),
    ],
    returnAsked: null,
    returnWindowOpen: false,
    allowedMoves: [],
    refundIfReturnedPaise: null,
    returned: [
      { unitsBack: 1, unitsWrittenOff: 1 },
      { unitsBack: 0, unitsWrittenOff: 1 },
    ],
    creditNoteNumber: 'CN/26-27/000012',
    // The cash is owed, so it may be paid back (#402).
    mayRecordPayback: true,
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(
    within(part('What came back'))
      .getAllByRole('listitem')
      .map((line) => line.textContent),
  ).toEqual([
    'Galaxy A56, Black: 1 back on sale, 1 written off',
    'Clear Case: None back on sale, 1 written off',
  ])
  expect(details()['GST invoice']).toContain('PK/26-27/000123, taken back by CN/26-27/000012')
  expect(details()['Payment']).toContain('Paid in cash, owed back to the shopper')
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Record the cash paid back',
    'Download invoice',
    'Download credit note',
  ])
  expect(
    within(part('What happened')).getByText('The screen of one phone is cracked.'),
  ).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'The return' })).toBeNull()
})

/** The same order returned with every unit back, and its cash paid back by UPI (#402). */
const PAID_BACK = {
  ...ASKED,
  status: 'RETURNED',
  paymentStatus: 'REFUNDED',
  returnAsked: null,
  returnWindowOpen: false,
  allowedMoves: [],
  refundIfReturnedPaise: null,
  returned: [
    { unitsBack: 2, unitsWrittenOff: 0 },
    { unitsBack: 1, unitsWrittenOff: 0 },
  ],
  creditNoteNumber: 'CN/26-27/000012',
  mayRecordPayback: false,
  cashPayback: {
    amountPaise: 6_004_600,
    way: 'UPI',
    upiId: 'priya.s@okaxis',
    accountNumber: null,
    ifsc: null,
    reference: '412345678901',
    paidBackBy: 'ramesh',
    paidBackAt: '2026-12-29T10:00:00Z',
    forgottenAt: null,
  },
} satisfies AdminOrder

// W7 of docs/design/test/issue-402-cash-paid-back.md
it('shows the cash paid back, where it went, who recorded it and when', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...PAID_BACK,
    cashPayback: { ...PAID_BACK.cashPayback, paidBackBy: 'asha' },
  })
  api.answers('get', NAMES, { items: [...NAMED.items, { id: 'asha', name: 'Asha Rao' }] })

  await open()

  expect(details()['Payment']).toBe(
    'Paid in cash, and paid back to the shopper' +
      'Recorded by Ramesh Kumar, 24 December 2026 at 12:00 pm.' +
      'Paid back ₹60,046 by UPI to priya.s@okaxis, reference 412345678901.' +
      'Recorded by Asha Rao, 29 December 2026 at 3:30 pm.',
  )
  // The admin who paid back is asked for by name, also when nobody else on the page is that admin.
  expect(api.calls.find((call) => call.startsWith(`GET ${NAMES}`))).toContain('id=asha')
  expect(screen.queryByRole('button', { name: 'Record the cash paid back' })).toBeNull()
})

it('says why where the cash went is gone, once the shopper deleted the account', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...PAID_BACK,
    cashPayback: { ...PAID_BACK.cashPayback, upiId: null, forgottenAt: '2027-01-02T09:00:00Z' },
  })
  api.answers('get', NAMES, { items: [{ id: 'ramesh', name: 'Ramesh Kumar' }] })

  await open()

  expect(details()['Payment']).toContain(
    'Paid back ₹60,046 by UPI, reference 412345678901. Where it went was forgotten when the shopper deleted the account.',
  )
  expect(details()['Payment']).not.toContain('@')
  expect(details()['Shopper']).toBe('An account that was deleted')
})

it('says nothing of a return before the order is delivered', async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...PACKED, returnLastDay: null, returnWindowOpen: false })
  api.answers('get', NAMES, NAMED)
  api.answers('get', COURIERS, { items: [SWIFT] })

  await open()

  expect(screen.queryByRole('region', { name: 'The return' })).toBeNull()
})

// W5 of docs/design/test/issue-431-e-way-bills.md
it('shows the e-way bill under each parcel that left with one', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...SHIPPED_AGAIN,
    shipRequest: {
      courierId: 'swift',
      trackingNumber: 'AWB 123',
      ewayBillNumber: '431000000001',
      askedBy: 'ramesh',
      askedAt: '2026-12-22T13:00:00Z',
    },
    replacementShipRequest: {
      ...SHIPPED_AGAIN.replacementShipRequest,
      ewayBillNumber: '431000000002',
    },
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(within(part('The parcel')).getByText('E-way bill 4310 0000 0001')).toBeTruthy()
  expect(within(part('The replacement')).getByText('E-way bill 4310 0000 0002')).toBeTruthy()
})

it('shows no e-way bill under a parcel that left without one', async () => {
  const api = standInApi()
  api.answers('get', ORDER, SHIPPED_AGAIN)
  api.answers('get', NAMES, NAMED)

  await open()

  expect(within(part('The parcel')).queryByText(/E-way bill/)).toBeNull()
  expect(within(part('The replacement')).queryByText(/E-way bill/)).toBeNull()
})

/** The shipped order whose tracking number an admin corrected twice, the second time by another admin (#453). */
const CORRECTED = {
  ...SHIPPED,
  correctableParcel: 'SALE',
  shipment: {
    ...SHIPPED.shipment,
    trackingNumber: 'AWB 125',
    trackingLink: 'https://courier.example/track/AWB%20125',
  },
  trackingCorrections: [
    { parcel: 'SALE', from: 'AWB 123', to: 'AWB 124', byId: 'ramesh', at: '2026-12-22T14:00:00Z' },
    { parcel: 'SALE', from: 'AWB 124', to: 'AWB 125', byId: 'asha', at: '2026-12-22T14:30:00Z' },
  ],
} satisfies AdminOrder

// W1 of docs/design/test/issue-453-correct-tracking-number.md
it('offers to correct the tracking number in the box of the parcel on its way, and only there', async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...SHIPPED, correctableParcel: 'SALE' })
  api.answers('get', NAMES, NAMED)

  await open()

  const parcel = within(part('The parcel'))
  expect(parcel.getByRole('button', { name: 'Correct the tracking number' })).toBeTruthy()
  // The next step and the other steps keep their places, and the papers theirs (#424).
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Mark as delivered',
    'Record as come back',
    'Download invoice',
    'Correct the tracking number',
  ])
  expect(screen.queryByRole('region', { name: 'The replacement' })).toBeNull()
})

it("offers to correct the replacement's number in its own box, and not the sale's", async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...SHIPPED_AGAIN, correctableParcel: 'REPLACEMENT' })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(
    within(part('The replacement')).getByRole('button', { name: 'Correct the tracking number' }),
  ).toBeTruthy()
  expect(within(part('The parcel')).queryByRole('button')).toBeNull()
})

it('offers no correction of a parcel that the API does not name', async () => {
  const api = standInApi()
  api.answers('get', ORDER, { ...DELIVERED, correctableParcel: null })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(screen.queryByRole('button', { name: 'Correct the tracking number' })).toBeNull()
})

// W5
it('lists each correction among the moves, with both numbers, who made it and when', async () => {
  const api = standInApi()
  api.answers('get', ORDER, CORRECTED)
  api.answers('get', NAMES, { items: [...NAMED.items, { id: 'asha', name: 'Asha Verma' }] })

  await open()

  expect(
    within(part('What happened'))
      .getAllByRole('listitem')
      .map((item) => item.textContent),
  ).toEqual([
    'Placed by the shopper, 22 December 2026 at 3:00 pm',
    'Packed by Ramesh Kumar, 22 December 2026 at 4:30 pmPacked with a spare charger',
    'Shipped by Ramesh Kumar, 22 December 2026 at 6:45 pm',
    'Tracking number corrected by Ramesh Kumar, 22 December 2026 at 7:30 pmFrom AWB 123 to AWB 124.',
    'Tracking number corrected by Asha Verma, 22 December 2026 at 8:00 pmFrom AWB 124 to AWB 125.',
  ])
  expect(
    within(part('The parcel')).getByText(
      'On its way with Swift Couriers, tracking number AWB 125.',
    ),
  ).toBeTruthy()
  // Every admin who corrected a number is named with the rest, in the one call.
  expect(api.calls).toContain(`GET ${NAMES}?id=priya&id=ramesh&id=asha`)
})

// H1 of docs/design/test/issue-455-day-of-delivery.md
it('says the day on which the courier delivered it, beside the moment that an admin recorded it', async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...DELIVERED,
    history: [
      ...DELIVERED.history.slice(0, 3),
      {
        ...step('SHIPPED', 'DELIVERED', 'ADMIN', 'ramesh', null, '2026-12-25T05:00:00Z'),
        deliveredOn: '2026-12-23',
      },
    ],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  const steps = within(part('What happened')).getAllByRole('listitem')
  expect(steps.at(-1)?.textContent).toBe(
    'Delivered by Ramesh Kumar, 25 December 2026 at 10:30 amReached the shopper on 23 December 2026, as the courier said.',
  )
  // No other step has a day of delivery.
  expect(within(part('What happened')).getAllByText(/Reached the shopper on/)).toHaveLength(1)
})

it("names the replacement's correction in its own words, and an admin whose account was deleted", async () => {
  const api = standInApi()
  api.answers('get', ORDER, {
    ...SHIPPED_AGAIN,
    trackingCorrections: [
      {
        parcel: 'REPLACEMENT',
        from: 'AWB 456',
        to: 'AWB 457',
        byId: 'gone',
        at: '2026-12-27T11:00:00Z',
      },
    ],
  })
  api.answers('get', NAMES, NAMED)

  await open()

  expect(within(part('What happened')).getAllByRole('listitem').at(-1)?.textContent).toBe(
    "Replacement's tracking number corrected by an admin whose account was deleted, 27 December 2026 at 4:30 pmFrom AWB 456 to AWB 457.",
  )
})
