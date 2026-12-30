import { describe, expect, it } from 'vitest'
import type { OrderStatus, PaymentStatus } from '@/lib/orders'
import {
  CANCEL_REASONS,
  cameBackInWords,
  inWords,
  invoiceInWords,
  mismatchInWords,
  moverOf,
  ordersOf,
  orderPage,
  paidBackBy,
  pageWith,
  paybackInWords,
  PAYMENTS,
  paymentInWords,
  RETURN_REASONS,
  returnInWords,
  unfinishedShipping,
  type CashPayback,
  type Mismatch,
  type PaymentMethod,
} from './words'

const order = (
  paymentMethod: PaymentMethod,
  paymentStatus: PaymentStatus,
  status: OrderStatus = 'CONFIRMED',
) => ({ status, paymentMethod, paymentStatus, totalPaise: 6_004_700 })

// W1
describe('the payment in words, for whoever packs the order', () => {
  it.each([
    ['AWAITING', 'Online, not paid yet'],
    ['CAPTURED', 'Paid online'],
    ['FAILED', 'Online, the payment failed'],
    ['REFUND_PENDING', 'Paid online, the refund has started'],
    ['REFUNDED', 'Paid online, and refunded'],
  ] as const)('online and %s: %s', (payment, words) => {
    expect(paymentInWords(order('ONLINE', payment))).toBe(words)
  })

  it.each(['CONFIRMED', 'PACKED', 'SHIPPED'] as const)(
    'names the cash to collect while the parcel is still to come (%s)',
    (status) => {
      expect(paymentInWords(order('CASH_ON_DELIVERY', 'COD_PENDING', status))).toBe(
        'Cash on Delivery, ₹60,047 to collect',
      )
    },
  )

  it('asks for no cash once the parcel is not coming', () => {
    expect(paymentInWords(order('CASH_ON_DELIVERY', 'COD_PENDING', 'CANCELLED'))).toBe(
      'Cash on Delivery, nothing collected',
    )
  })

  // W9 of docs/design/test/issue-401-accept-returns.md
  it('says that the shop owes back the cash of a return accepted, and then that it paid it', () => {
    expect(paymentInWords(order('CASH_ON_DELIVERY', 'REFUND_PENDING', 'RETURNED'))).toBe(
      'Paid in cash, owed back to the shopper',
    )
    expect(paymentInWords(order('CASH_ON_DELIVERY', 'REFUNDED', 'RETURNED'))).toBe(
      'Paid in cash, and paid back to the shopper',
    )
    expect(paymentInWords(order('ONLINE', 'REFUND_PENDING', 'RETURNED'))).toBe(
      'Paid online, the refund has started',
    )
  })

  // W8 of docs/design/test/issue-152-returned-to-origin.md
  it('says why there is nothing to collect of a parcel that came back', () => {
    expect(paymentInWords(order('CASH_ON_DELIVERY', 'COD_PENDING', 'RTO'))).toBe(
      'Cash on Delivery, nothing to collect: the parcel came back.',
    )
    expect(paymentInWords(order('ONLINE', 'REFUND_PENDING', 'RTO'))).toBe(
      'Paid online, the refund has started',
    )
  })

  // W9 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md
  it.each(['DELIVERED', 'RETURN_REQUESTED', 'RETURNED'] as const)(
    'names the cash to come from the courier once the parcel came (%s)',
    (status) => {
      expect(paymentInWords(order('CASH_ON_DELIVERY', 'COD_PENDING', status))).toBe(
        'Cash on Delivery, ₹60,047 to come from the courier',
      )
    },
  )

  it.each([
    ['COD_COLLECTED', 'Cash on Delivery, collected'],
    ['REFUND_PENDING', 'Paid in cash, owed back to the shopper'],
    ['REFUNDED', 'Paid in cash, and paid back to the shopper'],
  ] as const)('in cash and %s: %s', (payment, words) => {
    expect(paymentInWords(order('CASH_ON_DELIVERY', payment, 'DELIVERED'))).toBe(words)
  })

  it('says only the way for a pair that the database never allows', () => {
    expect(paymentInWords(order('ONLINE', 'COD_PENDING'))).toBe('Online')
    expect(paymentInWords(order('CASH_ON_DELIVERY', 'CAPTURED'))).toBe('Cash on Delivery')
  })
})

// W8 of docs/design/test/issue-152-returned-to-origin.md
describe('what came back of a parcel', () => {
  it.each([
    [2, 0, '2 back on sale'],
    [1, 1, '1 back on sale, 1 written off'],
    [0, 2, 'None back on sale, 2 written off'],
  ])('%i back and %i written off: %s', (unitsBack, unitsWrittenOff, words) => {
    expect(cameBackInWords({ unitsBack, unitsWrittenOff })).toBe(words)
  })

  it('names the credit note beside the invoice that it took back', () => {
    expect(invoiceInWords('PK/26-27/000123', 'CN/26-27/000012')).toBe(
      'PK/26-27/000123, taken back by CN/26-27/000012',
    )
    expect(invoiceInWords('PK/26-27/000123', null)).toBe('PK/26-27/000123')
    expect(invoiceInWords('PK/26-27/000123', undefined)).toBe('PK/26-27/000123')
  })
})

// W2
it('names every payment status of the filter once', () => {
  const words = Object.values(PAYMENTS)
  expect(Object.keys(PAYMENTS).sort()).toEqual([
    'AWAITING',
    'CAPTURED',
    'COD_COLLECTED',
    'COD_PENDING',
    'FAILED',
    'REFUNDED',
    'REFUND_PENDING',
  ])
  expect(new Set(words).size).toBe(words.length)
})

// W3
// W25 of #139
describe('a payment that does not fit its order', () => {
  const mismatch = (kind: Mismatch['kind'], currency = 'INR', takenPaise = 6_004_600) => ({
    kind,
    takenPaise,
    currency,
    at: '2026-12-22T09:32:00Z',
  })

  it.each([
    [mismatch('AMOUNT'), 'Razorpay has a payment of ₹60,046, and this order costs ₹60,047.'],
    [
      mismatch('CURRENCY', 'USD', 6_004_700),
      'Razorpay has a payment of $60,047.00, and this order costs ₹60,047.',
    ],
    // A yen has no smaller unit.
    [
      mismatch('CURRENCY', 'JPY', 6_004_700),
      'Razorpay has a payment of JP¥60,04,700, and this order costs ₹60,047.',
    ],
    [mismatch('ORDER'), 'Razorpay says that this payment of ₹60,046 is for something else.'],
    [mismatch('REFUNDED'), 'Razorpay gave the ₹60,046 of this payment back.'],
  ])('%o', (wrong, words) => {
    expect(mismatchInWords(wrong, 6_004_700)).toBe(words)
  })
})

describe('who made a move', () => {
  const names = new Map([['ramesh', 'Ramesh Kumar']])

  it.each([
    [{ by: 'SHOPPER', byId: 'priya' }, 'by the shopper'],
    [{ by: 'ADMIN', byId: 'ramesh' }, 'by Ramesh Kumar'],
    [{ by: 'ADMIN', byId: 'gone' }, 'by an admin whose account was deleted'],
    [{ by: 'SYSTEM', byId: null }, 'by the shop'],
  ] as const)('%o is %s', (step, words) => {
    expect(moverOf(step, names)).toBe(words)
  })
})

describe('the addresses of orders', () => {
  it('lead to one order and to the orders of one account', () => {
    expect(orderPage('PK2612-00042')).toBe('/admin/orders/PK2612-00042')
    expect(orderPage('a/b?c')).toBe('/admin/orders/a%2Fb%3Fc')
    expect(ordersOf('priya')).toBe('/admin/orders?shopper=priya')
  })

  it('keep the other filters, in the order of their names, and begin a new filter at its first page', () => {
    const filters = new URLSearchParams('page=3&shopper=priya&status=CONFIRMED')

    expect(pageWith(filters, 'page', '4')).toBe(
      '/admin/orders?page=4&shopper=priya&status=CONFIRMED',
    )
    expect(pageWith(filters, 'page', '1')).toBe('/admin/orders?shopper=priya&status=CONFIRMED')
    expect(pageWith(filters, 'number', '42')).toBe(
      '/admin/orders?number=42&shopper=priya&status=CONFIRMED',
    )
    expect(pageWith(filters, 'status')).toBe('/admin/orders?shopper=priya')
    expect(pageWith(new URLSearchParams('sort=OLDEST'), 'sort', 'NEWEST')).toBe('/admin/orders')
  })

  it('name each filter in words, with the list without it', () => {
    const filters = new URLSearchParams(
      'from=2026-12-01&number=0042&page=2&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
    )

    expect(
      Object.fromEntries(inWords(filters, 'Priya Sharma').map((f) => [f.text, f.without])),
    ).toEqual({
      'Number with 0042':
        '/admin/orders?from=2026-12-01&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
      'Status: Confirmed':
        '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&to=2026-12-31',
      'Way to pay: Cash on Delivery':
        '/admin/orders?from=2026-12-01&number=0042&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
      'Payment: Cash to collect':
        '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&shopper=priya&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
      'The orders of Priya Sharma':
        '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
      'From 1 December 2026':
        '/admin/orders?number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
      'Until 31 December 2026':
        '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&status=CONFIRMED',
      'The oldest first':
        '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&status=CONFIRMED&to=2026-12-31',
      'Page 2':
        '/admin/orders?from=2026-12-01&number=0042&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper=priya&sort=OLDEST&status=CONFIRMED&to=2026-12-31',
    })
  })

  it('name an account that was deleted, and a value that they do not know as it is', () => {
    const filters = new URLSearchParams('shopper=gone&status=LOST')

    expect(inWords(filters, null).map(({ text }) => text)).toEqual([
      'Status: LOST',
      'The orders of an account that was deleted',
    ])
  })
})

// W8 of #153
describe('the reasons of an admin who cancels', () => {
  it('have words of their own, each different, with no digit and no code', () => {
    const words = Object.values(CANCEL_REASONS)

    expect(Object.keys(CANCEL_REASONS)).toEqual([
      'OUT_OF_STOCK',
      'SHOPPER_ASKED',
      'ADDRESS_NOT_REACHABLE',
      'SUSPECTED_FRAUD',
      'OTHER',
    ])
    expect(new Set(words).size).toBe(words.length)
    for (const said of words) {
      expect(said).toMatch(/^[A-Z][a-z ,]+$/)
    }
  })
})

// W4 of docs/design/test/issue-149-pack-and-ship.md
describe('a shipping that began and did not finish', () => {
  const request = {
    courierId: 'old',
    trackingNumber: 'OP-77',
    askedBy: 'ramesh',
    askedAt: '2026-12-25T09:00:00Z',
  }

  it('names when, by its day and hour in India, the courier and the number', () => {
    expect(
      unfinishedShipping(request, [
        { id: 'swift', name: 'Swift Couriers', status: 'OFFERED' },
        { id: 'old', name: 'Old Post', status: 'HIDDEN' },
      ]),
    ).toBe(
      'Shipping began 25 December 2026 at 2:30 pm with Old Post, tracking number OP-77, and did not' +
        ' finish. Finish it to issue the invoice and email the shopper.',
    )
  })

  it('still reads when its courier is not in the list', () => {
    expect(unfinishedShipping(request, [])).toContain('with its courier, tracking number OP-77')
  })

  // W4 of docs/design/test/issue-431-e-way-bills.md
  it('names its e-way bill in groups of four, when it has one', () => {
    expect(unfinishedShipping({ ...request, ewayBillNumber: '431000000001' }, [])).toContain(
      'tracking number OP-77, e-way bill 4310 0000 0001, and did not finish.',
    )
    expect(unfinishedShipping({ ...request, ewayBillNumber: null }, [])).not.toContain('e-way')
  })
})

// W5 of docs/design/test/issue-151-returns.md
describe('where an order stands with its return', () => {
  const delivered = {
    status: 'DELIVERED',
    returnLastDay: '2027-01-09',
    returnWindowOpen: true,
    returnAsked: null,
  } as const

  it('names the last day while a return may be asked for, and that the time ended after it', () => {
    expect(returnInWords(delivered)).toBe('A return may be asked for until 9 January 2027.')
    expect(returnInWords({ ...delivered, returnWindowOpen: false })).toBe(
      'The time to ask for a return ended on 9 January 2027.',
    )
  })

  it('names when and why a return was asked for, while the order waits for it', () => {
    expect(
      returnInWords({
        ...delivered,
        status: 'RETURN_REQUESTED',
        returnAsked: { reason: 'FAULTY', askedAt: '2027-01-04T19:00:00Z' },
      }),
    ).toBe('Asked for on 5 January 2027: It does not work.')
  })

  // W7 of docs/design/test/issue-403-replacement.md
  it('says that a return was accepted with a replacement, which waits to be shipped', () => {
    expect(returnInWords({ ...delivered, status: 'REPLACEMENT_DUE', returnLastDay: null })).toBe(
      'Accepted with a replacement of the same item at no charge. It is held in stock, and waits to be shipped.',
    )
  })

  it('says nothing before delivery, or at any other status', () => {
    expect(returnInWords({ ...delivered, status: 'SHIPPED', returnLastDay: null })).toBeNull()
    expect(returnInWords({ ...delivered, returnLastDay: null })).toBeNull()
    expect(returnInWords({ ...delivered, status: 'RETURNED' })).toBeNull()
    expect(returnInWords({ ...delivered, status: 'RETURN_REQUESTED' })).toBeNull()
  })

  it('has words for each of the three reasons', () => {
    expect(Object.keys(RETURN_REASONS)).toEqual(['DAMAGED', 'FAULTY', 'WRONG_ITEM'])
    for (const words of Object.values(RETURN_REASONS)) expect(words).not.toMatch(/[A-Z]{2,}|_/)
  })
})

// W8 of docs/design/test/issue-402-cash-paid-back.md
describe('the cash paid back of a returned order', () => {
  const upi: CashPayback = {
    amountPaise: 2_999_900,
    way: 'UPI',
    upiId: 'shopper.402@okaxis',
    accountNumber: null,
    ifsc: null,
    reference: '412345678901',
    paidBackBy: 'a1',
    paidBackAt: '2026-12-29T10:00:00Z',
    forgottenAt: null,
  }
  const bank: CashPayback = {
    ...upi,
    amountPaise: 1_29_999_50,
    way: 'BANK_TRANSFER',
    upiId: null,
    accountNumber: '123456789012',
    ifsc: 'SBIN0001234',
    reference: 'SBIN526363123456',
  }

  it("names the amount, the way, where it went and the bank's reference", () => {
    expect(paybackInWords(upi)).toBe(
      'Paid back ₹29,999 by UPI to shopper.402@okaxis, reference 412345678901.',
    )
    expect(paybackInWords(bank)).toBe(
      'Paid back ₹1,29,999.50 by bank transfer to account 123456789012, IFSC SBIN0001234, reference SBIN526363123456.',
    )
  })

  it('says why where it went is gone, once the shopper deleted the account', () => {
    const forgotten = {
      ...bank,
      accountNumber: null,
      ifsc: null,
      forgottenAt: '2027-01-02T09:00:00Z',
    }
    expect(paybackInWords(forgotten)).toBe(
      'Paid back ₹1,29,999.50 by bank transfer, reference SBIN526363123456. Where it went was forgotten when the shopper deleted the account.',
    )
    expect(
      paybackInWords({ ...upi, upiId: null, forgottenAt: '2027-01-02T09:00:00Z' }),
    ).not.toContain('@')
  })

  it('names the admin who recorded it and when, or that their account was deleted', () => {
    expect(paidBackBy(upi, new Map([['a1', 'Asha Verma']]))).toBe(
      'Recorded by Asha Verma, 29 December 2026 at 3:30 pm.',
    )
    expect(paidBackBy(upi, new Map())).toBe(
      'Recorded by an admin whose account was deleted, 29 December 2026 at 3:30 pm.',
    )
  })
})
