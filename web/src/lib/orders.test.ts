import { describe, expect, it } from 'vitest'
import {
  confirmationOf,
  dayOf,
  headingOf,
  moreLinesOf,
  orderPageOf,
  ordersPage,
  parcelInWords,
  paymentOf,
  payPageOf,
  returnUntil,
  STATUSES,
  stepOf,
  whereItStands,
  type OrderStatus,
  type PaymentStatus,
  type ShownOrder,
} from './orders'

it('leads to the page of an order by its number', () => {
  expect(confirmationOf('PK2612-00042')).toBe('/orders/PK2612-00042/confirmation')
  // Whatever stands in an address of the page, it stays one part of it.
  expect(confirmationOf('a/../b?c')).toBe('/orders/a%2F..%2Fb%3Fc/confirmation')
  expect(payPageOf('PK2612-00043')).toBe('/orders/PK2612-00043/pay')
  expect(payPageOf('a/../b?c')).toBe('/orders/a%2F..%2Fb%3Fc/pay')
})

it('writes the day of an order as it was in India', () => {
  expect(dayOf('2026-12-22T09:30:00Z')).toBe('22 December 2026')
  // A quarter past midnight in India is still the day before in London.
  expect(dayOf('2026-12-22T18:45:00Z')).toBe('23 December 2026')
})

it('says where an order stands, and thanks for none that is cancelled', () => {
  expect(headingOf({ status: 'CONFIRMED' })).toBe('Thank you, your order is placed')
  expect(headingOf({ status: 'PENDING_PAYMENT' })).toBe('Your order waits for its payment')
  expect(headingOf({ status: 'CANCELLED' })).toBe('This order is cancelled')
  for (const status of [
    'PACKED',
    'SHIPPED',
    'DELIVERED',
    'RTO',
    'RETURN_REQUESTED',
    'RETURNED',
    'REPLACEMENT_DUE',
  ] as const)
    expect(headingOf({ status })).toBe('Thank you, your order is placed')
})

// T1
describe('the words of each status', () => {
  const days = { fewestDays: 2, mostDays: 4 }

  it('has a word and a sentence for each, as the design says', () => {
    expect(
      Object.fromEntries(
        Object.keys(STATUSES).map((status) => [
          status,
          [
            STATUSES[status as OrderStatus].word,
            whereItStands({ status: status as OrderStatus, ...days }),
          ],
        ]),
      ),
    ).toEqual({
      PENDING_PAYMENT: [
        'Waiting for payment',
        'When your payment is through, we send you an email.',
      ],
      CONFIRMED: [
        'Confirmed',
        'We are getting it ready. It comes in 2 to 4 days from the day of the order.',
      ],
      PACKED: [
        'Packed',
        'It is packed and leaves us soon. It comes in 2 to 4 days from the day of the order.',
      ],
      SHIPPED: [
        'Shipped',
        'It is on its way to you. It comes in 2 to 4 days from the day of the order.',
      ],
      DELIVERED: ['Delivered', 'It was delivered.'],
      RTO: ['Back with us', 'The courier could not deliver it and brought it back to us.'],
      RETURN_REQUESTED: [
        'Return requested',
        'You asked to return it, and we are looking at your request.',
      ],
      RETURNED: ['Returned', 'We have it back.'],
      // W8 of docs/design/test/issue-403-replacement.md
      REPLACEMENT_DUE: [
        'Replacement coming',
        'We have your return, and we are sending you the same item again.',
      ],
      // W8 of docs/design/test/issue-435-ship-replacement.md
      REPLACEMENT_SHIPPED: [
        'Replacement shipped',
        'Your replacement is on its way to you, at no charge.',
      ],
      REPLACED: ['Replaced', 'Your replacement was delivered.'],
      CANCELLED: ['Cancelled', 'This order is cancelled.'],
    })
  })

  it('takes the days of the order itself', () => {
    expect(whereItStands({ status: 'SHIPPED', fewestDays: 1, mostDays: 1 })).toBe(
      'It is on its way to you. It comes in 1 day from the day of the order.',
    )
    expect(whereItStands({ status: 'CONFIRMED', fewestDays: 5, mostDays: 9 })).toContain(
      'in 5 to 9 days',
    )
  })
})

// T2
describe('the words of the payment', () => {
  const order = (
    paymentMethod: ShownOrder['paymentMethod'],
    paymentStatus: PaymentStatus,
    status: OrderStatus = 'CONFIRMED',
  ) => paymentOf({ paymentMethod, paymentStatus, status, totalPaise: 6004700 })

  it('says how an order paid online stands, for every payment status that the database allows', () => {
    expect(
      (['AWAITING', 'CAPTURED', 'FAILED', 'REFUND_PENDING', 'REFUNDED'] as const).map((paid) =>
        order('ONLINE', paid),
      ),
    ).toEqual([
      'Online, not paid yet.',
      'Paid online.',
      'Online, not paid.',
      'Paid online. The refund has started.',
      'Paid online, and refunded.',
    ])
  })

  it('says how an order in cash stands, for every payment status that the database allows', () => {
    expect(
      (['COD_PENDING', 'COD_COLLECTED', 'REFUND_PENDING', 'REFUNDED'] as const).map((paid) =>
        order('CASH_ON_DELIVERY', paid, 'CANCELLED'),
      ),
    ).toEqual([
      'Cash on Delivery.',
      'Paid in cash on delivery.',
      'Paid in cash. We pay it back to you, and get in touch to ask where to send it.',
      'Paid in cash, and refunded.',
    ])
  })

  // W8 of docs/design/test/issue-403-replacement.md
  it('says that the payment of an order waiting for its replacement stays, and nothing of a refund', () => {
    expect(order('ONLINE', 'CAPTURED', 'REPLACEMENT_DUE')).toBe('Paid online.')
    expect(order('CASH_ON_DELIVERY', 'COD_COLLECTED', 'REPLACEMENT_DUE')).toBe(
      'Paid in cash on delivery.',
    )
  })

  // W9 of docs/design/test/issue-401-accept-returns.md
  it('says that the cash of a return accepted is paid back, and how', () => {
    expect(order('CASH_ON_DELIVERY', 'REFUND_PENDING', 'RETURNED')).toBe(
      'Paid in cash. We pay it back to you, and get in touch to ask where to send it.',
    )
    expect(order('ONLINE', 'REFUND_PENDING', 'RETURNED')).toBe(
      'Paid online. The refund has started.',
    )
  })

  // W11 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md
  it.each(['DELIVERED', 'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE'] as const)(
    'says that the shopper paid in cash once the parcel came (%s), whether the shop has the cash yet or not',
    (status) => {
      expect(order('CASH_ON_DELIVERY', 'COD_PENDING', status)).toBe('Paid in cash on delivery.')
      expect(order('CASH_ON_DELIVERY', 'COD_COLLECTED', status)).toBe('Paid in cash on delivery.')
    },
  )

  it('asks for cash, with the order total, only while the parcel is still to come', () => {
    const statuses = Object.keys(STATUSES) as OrderStatus[]
    const asking = statuses.filter((status) =>
      order('CASH_ON_DELIVERY', 'COD_PENDING', status).includes('you pay'),
    )

    expect(asking).toEqual(['CONFIRMED', 'PACKED', 'SHIPPED'])
    expect(order('CASH_ON_DELIVERY', 'COD_PENDING', 'SHIPPED')).toBe(
      'Cash on Delivery: you pay ₹60,047 when the parcel comes.',
    )
    expect(order('CASH_ON_DELIVERY', 'COD_PENDING', 'CANCELLED')).toBe('Cash on Delivery.')
  })

  // W8 of docs/design/test/issue-152-returned-to-origin.md
  it('says that there is nothing to pay for a parcel that came back', () => {
    expect(order('CASH_ON_DELIVERY', 'COD_PENDING', 'RTO')).toBe(
      'Cash on Delivery: nothing to pay, the parcel came back.',
    )
    expect(order('ONLINE', 'REFUND_PENDING', 'RTO')).toBe('Paid online. The refund has started.')
    expect(order('ONLINE', 'REFUNDED', 'RTO')).toBe('Paid online, and refunded.')
  })
})

// T3
it('names each step by where it went, and by where it came from where that matters', () => {
  expect(stepOf({ from: null, to: 'CONFIRMED' })).toBe('Placed')
  expect(stepOf({ from: null, to: 'PENDING_PAYMENT' })).toBe('Placed')
  expect(stepOf({ from: 'PENDING_PAYMENT', to: 'CONFIRMED' })).toBe('Paid')
  expect(stepOf({ from: 'CANCELLED', to: 'CONFIRMED' })).toBe('Paid late, confirmed again')
  expect(stepOf({ from: 'RETURN_REQUESTED', to: 'DELIVERED' })).toBe('Return not accepted')
  expect(stepOf({ from: 'SHIPPED', to: 'DELIVERED' })).toBe('Delivered')
  expect(stepOf({ from: 'CONFIRMED', to: 'PACKED' })).toBe('Packed')
  expect(stepOf({ from: 'PENDING_PAYMENT', to: 'CANCELLED' })).toBe('Cancelled')
  expect(stepOf({ from: 'SHIPPED', to: 'RTO' })).toBe('Back with us')
})

// T4
it('says how many more products an order has, and writes the address of each page of the list', () => {
  expect(moreLinesOf(1)).toBe('')
  expect(moreLinesOf(2)).toBe('and 1 more product')
  expect(moreLinesOf(4)).toBe('and 3 more products')
  expect(ordersPage(1)).toBe('/account/orders')
  expect(ordersPage(2)).toBe('/account/orders?page=2')
  expect(orderPageOf('PK2612-00042')).toBe('/account/orders/PK2612-00042')
  expect(orderPageOf('a/../b?c')).toBe('/account/orders/a%2F..%2Fb%3Fc')
})

// T5
it('writes no code and no word in capitals in any sentence', () => {
  const sentences = [
    ...Object.values(STATUSES).flatMap(({ word, now }) => [word, now]),
    ...(
      [
        'AWAITING',
        'CAPTURED',
        'FAILED',
        'COD_PENDING',
        'COD_COLLECTED',
        'REFUND_PENDING',
        'REFUNDED',
      ] as const
    ).flatMap((paid) => [
      paymentOf({
        paymentMethod: 'ONLINE',
        paymentStatus: paid,
        status: 'CONFIRMED',
        totalPaise: 100,
      }),
      paymentOf({
        paymentMethod: 'CASH_ON_DELIVERY',
        paymentStatus: paid,
        status: 'CONFIRMED',
        totalPaise: 100,
      }),
    ]),
  ]
  for (const sentence of sentences) expect(sentence).not.toMatch(/[A-Z]{2,}|_/)
})

// W6 of docs/design/test/issue-149-pack-and-ship.md, W10 of #150 and W8 of #152
it('says where a parcel is, with its courier and its number as typed, as the order stands', () => {
  const parcel = { courier: 'Swift Couriers', trackingNumber: 'AWB 123/4' }
  for (const status of ['SHIPPED', 'CANCELLED'] as const) {
    expect(parcelInWords(parcel, status), status).toBe(
      'On its way with Swift Couriers, tracking number AWB 123/4.',
    )
  }
  for (const status of [
    'DELIVERED',
    'RETURN_REQUESTED',
    'RETURNED',
    'REPLACEMENT_DUE',
    'REPLACEMENT_SHIPPED',
    'REPLACED',
  ] as const) {
    expect(parcelInWords(parcel, status), status).toBe(
      'Delivered by Swift Couriers, tracking number AWB 123/4.',
    )
  }
  expect(parcelInWords(parcel, 'RTO')).toBe(
    'Came back with Swift Couriers, tracking number AWB 123/4.',
  )
  // W6 of docs/design/test/issue-435-ship-replacement.md: the replacement's own parcel, on its way until it is replaced.
  expect(parcelInWords(parcel, 'REPLACEMENT_SHIPPED', true)).toBe(
    'On its way with Swift Couriers, tracking number AWB 123/4.',
  )
  expect(parcelInWords(parcel, 'REPLACED', true)).toBe(
    'Delivered by Swift Couriers, tracking number AWB 123/4.',
  )
})

// W4 of docs/design/test/issue-151-returns.md
it('says until when a delivered order may be asked to return, only while the API names the day', () => {
  expect(returnUntil({ returnLastDay: '2027-01-09' })).toBe(
    'If it arrived damaged, does not work or is not what you ordered, you can ask us to return it until 9 January 2027.',
  )
  expect(returnUntil({ returnLastDay: null })).toBeNull()
  expect(returnUntil({})).toBeNull()
})
