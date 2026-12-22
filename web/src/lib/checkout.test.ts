import { describe, expect, it } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { CASE, GONE, HOME, OFFICE, PLACED, QUOTE } from '@/test/checkout'
import {
  afterSaving,
  ASKS_FOR_A_FRESH_QUOTE,
  attemptFor,
  checkoutWith,
  chosenIn,
  correctionOf,
  couponNote,
  deliveryNote,
  freeDeliveryNote,
  gstNote,
  isForCheckout,
  lineNote,
  placedNote,
  priceChangedNote,
  problemNotes,
  type Problem,
} from './checkout'

describe('the choice of the checkout', () => {
  it('takes the address that the address of the page names', () => {
    expect(chosenIn({ address: OFFICE.id, pay: 'cash' }, [HOME, OFFICE])).toEqual({
      address: OFFICE.id,
      pay: 'CASH_ON_DELIVERY',
    })
  })

  it('takes the default address, the first one, for none or one that is not in the book', () => {
    for (const address of [undefined, 'gone', ['a', 'b']]) {
      expect(chosenIn({ address }, [HOME, OFFICE])).toEqual({ address: HOME.id, pay: 'ONLINE' })
    }
  })

  it('has nothing to choose without an address', () => {
    expect(chosenIn({ address: HOME.id }, [])).toBeNull()
  })

  it('pays online unless the address of the page says cash', () => {
    for (const pay of [undefined, 'online', 'CASH_ON_DELIVERY', ['cash', 'cash']]) {
      expect(chosenIn({ pay }, [HOME])?.pay).toBe('ONLINE')
    }
  })

  it('writes the address of the page back, so that it reads in again the same', () => {
    for (const chosen of [
      { address: HOME.id, pay: 'ONLINE' },
      { address: OFFICE.id, pay: 'CASH_ON_DELIVERY' },
    ] as const) {
      const asked = Object.fromEntries(new URL(checkoutWith(chosen), 'https://x').searchParams)
      expect(chosenIn(asked, [HOME, OFFICE])).toEqual(chosen)
    }
    expect(checkoutWith({ address: HOME.id, pay: 'ONLINE' })).toBe(`/checkout?address=${HOME.id}`)
  })

  it('leads back from the address form to the checkout only when the checkout sent the shopper', () => {
    expect(isForCheckout({ for: 'checkout' })).toBe(true)
    expect(isForCheckout({})).toBe(false)
    expect(isForCheckout({ for: ['checkout', 'checkout'] })).toBe(false)
    expect(afterSaving(true, 'a-7')).toBe('/checkout?address=a-7')
    expect(afterSaving(false, 'a-7')).toBe('/account/addresses')
    expect(correctionOf('a-7')).toBe('/account/addresses/a-7?for=checkout')
  })
})

describe('the words of the checkout', () => {
  // P6, P10: the checkout and the page of an order say it with this one function.
  it('says the GST that a total holds, inside the state and to another', () => {
    expect(
      gstNote({ supply: 'WITHIN_STATE', cgstPaise: 457986, sgstPaise: 457985, igstPaise: 0 }),
    ).toBe('Inclusive of GST: CGST ₹4,579.86 and SGST ₹4,579.85.')
    expect(
      gstNote({ supply: 'BETWEEN_STATES', cgstPaise: 0, sgstPaise: 0, igstPaise: 458367 }),
    ).toBe('Inclusive of GST: IGST ₹4,583.67.')
  })

  it('says the days of delivery as the page of a product does', () => {
    expect(deliveryNote(QUOTE.delivery)).toBe('Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.')
    expect(deliveryNote({ ...QUOTE.delivery, fewestDays: 1, mostDays: 1 })).toBe(
      'Delivery to Lucknow, Uttar Pradesh in 1 day.',
    )
    for (const outcome of ['NOT_DELIVERED', 'NOT_DECIDED', 'UNKNOWN_PINCODE'] as const) {
      expect(
        deliveryNote({ ...QUOTE.delivery, outcome, fewestDays: null, mostDays: null }),
      ).toBeNull()
    }
  })

  it('says from which value delivery is free, when the quote says one', () => {
    expect(freeDeliveryNote({ ...QUOTE.delivery, freeFromPaise: 50000 })).toBe(
      'Free delivery on orders of ₹500 or more.',
    )
    expect(freeDeliveryNote({ ...QUOTE.delivery, freeFromPaise: 149950 })).toBe(
      'Free delivery on orders of ₹1,499.50 or more.',
    )
    expect(freeDeliveryNote(QUOTE.delivery)).toBeNull()
    expect(freeDeliveryNote({ ...QUOTE.delivery, freeFromPaise: undefined })).toBeNull()
  })

  it('says why a line cannot be ordered, and never how many units there are', () => {
    expect(lineNote(CASE)).toBeNull()
    expect(lineNote(GONE)).toBe('No longer sold. Please remove it from your cart.')
    expect(lineNote({ ...CASE, stock: 'OUT_OF_STOCK' })).toBe(
      'Out of stock just now. Please remove it from your cart.',
    )
    expect(lineNote({ ...CASE, stock: 'SHORT_OF_STOCK', quantity: 4 })).toBe(
      'We do not have 4 of this in stock just now. Please choose fewer in your cart.',
    )
  })

  it.each<[Problem, string, string | null]>([
    ['LINES_TO_CHANGE', 'Some things in your cart cannot be ordered as they are.', '/cart'],
    [
      'UNKNOWN_PINCODE',
      'We do not know the pincode 560001. Please check it.',
      correctionOf(OFFICE.id),
    ],
    [
      'STATE_DOES_NOT_FIT',
      'The pincode 560001 is in Uttar Pradesh, but the address says Karnataka.',
      correctionOf(OFFICE.id),
    ],
    ['NOT_DELIVERED', 'We do not deliver to Lucknow yet. Please choose another address.', null],
    [
      'CASH_NOT_OFFERED',
      'Cash on Delivery is not offered at this address. Please choose to pay online.',
      null,
    ],
    [
      'CASH_ABOVE_LIMIT',
      'Cash on Delivery is for orders up to ₹50,000. Please choose to pay online.',
      null,
    ],
    [
      'CASH_ORDERS_AT_LIMIT',
      'You have 2 orders on their way that you pay in cash, which is the most at once. Please choose to pay online.',
      null,
    ],
    [
      'COUPON_REFUSED',
      'The coupon does not work on this order. Please remove it, or choose another one.',
      null,
    ],
  ])('says in words what %s means, and where to put it right', (problem, text, fix) => {
    const cash = { ...QUOTE.cash, refusals: [problem], openOrders: 2 }
    const [note] = problemNotes({ ...QUOTE, problems: [problem], cash }, OFFICE)

    expect(note?.text).toBe(text)
    expect(note?.fix?.href ?? null).toBe(fix)
    // No name of the API, such as UTTAR_PRADESH, and no em dash.
    expect(text).not.toMatch(/[A-Z]{2,}_|_[A-Z]{2,}|\u2014/)
  })

  it('says that nobody decided yet, for an area without a decision', () => {
    const [note] = problemNotes(
      {
        ...QUOTE,
        problems: ['NOT_DELIVERED'],
        delivery: { ...QUOTE.delivery, outcome: 'NOT_DECIDED' },
      },
      HOME,
    )

    expect(note?.text).toBe(
      'We cannot say yet how long delivery to Lucknow takes, so we cannot take orders there yet. Please choose another address.',
    )
  })

  it('names the pincode where the directory knows no district', () => {
    const [note] = problemNotes(
      { ...QUOTE, problems: ['NOT_DELIVERED'], delivery: { ...QUOTE.delivery, district: null } },
      HOME,
    )

    expect(note?.text).toBe(
      'We do not deliver to the pincode 226001 yet. Please choose another address.',
    )
  })

  it('leaves out an empty cart, which has a page of its own, and keeps the order of the rest', () => {
    const notes = problemNotes(
      { ...QUOTE, problems: ['EMPTY_CART', 'LINES_TO_CHANGE', 'CASH_NOT_OFFERED'] },
      HOME,
    )

    expect(notes.map(({ text }) => text.split(' ')[0])).toEqual(['Some', 'Cash'])
  })
})

describe('placing an order', () => {
  it('is one attempt for one address, way to pay and total, and another for any other', () => {
    const home = { address: HOME.id, pay: 'ONLINE' } as const
    const attempts = [
      attemptFor(home, 6111100),
      attemptFor({ ...home, address: OFFICE.id }, 6111100),
      attemptFor({ ...home, pay: 'CASH_ON_DELIVERY' }, 6111100),
      attemptFor(home, 6111101),
    ]

    expect(attemptFor(home, 6111100)).toBe(attempts[0])
    expect(new Set(attempts).size).toBe(4)
  })

  it('is another attempt with another coupon, or without one', () => {
    const home = { address: HOME.id, pay: 'ONLINE' } as const
    const attempts = [
      attemptFor(home, 6111100),
      attemptFor(home, 6111100, 'DIWALI10'),
      attemptFor(home, 6111100, 'NEWYEAR'),
    ]

    expect(attemptFor(home, 6111100, null)).toBe(attempts[0])
    expect(attemptFor(home, 6111100, 'DIWALI10')).toBe(attempts[1])
    expect(new Set(attempts).size).toBe(3)
  })

  it('names both totals after a changed price, as the API worked them out', () => {
    expect(priceChangedNote(6111100, 5911100)).toBe(
      'The total changed from ₹61,111 to ₹59,111 since you looked. Please check your order and place it again.',
    )
    expect(priceChangedNote(6111100, 6111100)).toBe(
      'The total changed since you looked. Please check your order and place it again.',
    )
  })

  it('says what happens next with the order', () => {
    expect(placedNote(PLACED)).toBe('Your order waits for its payment.')
    expect(placedNote({ ...PLACED, paymentMethod: 'CASH_ON_DELIVERY', status: 'CONFIRMED' })).toBe(
      'You pay ₹61,111 in cash when the parcel comes.',
    )
  })

  // W8: a shopper meets these five, so each says what to do; the last is a mistake of our own page.
  it('has a sentence of its own for every refusal that a shopper can meet', () => {
    const general = explain(new ApiError({ code: 'internal_error', status: 500, requestId: null }))
    for (const code of [
      'price_changed',
      'not_enough_stock',
      'order_not_ready',
      'order_being_placed',
      'coupon_refused',
    ] as const) {
      expect(explain(new ApiError({ code, status: 409, requestId: null }))).not.toBe(general)
    }
    expect(explain(new ApiError({ code: 'order_key_reused', status: 400, requestId: null }))).toBe(
      general,
    )
  })
})

describe('a coupon at checkout', () => {
  const coupon = (
    outcome: Parameters<typeof couponNote>[0]['outcome'],
    minimumOrderPaise: number | null = null,
  ) => ({
    code: 'DIWALI10',
    outcome,
    minimumOrderPaise,
  })

  it.each([
    ['APPLIES', 'DIWALI10 takes ₹500 off your order.'],
    ['NOT_FOUND', 'There is no coupon DIWALI10. Please check the code.'],
    ['PAUSED', 'The coupon DIWALI10 cannot be used just now.'],
    ['NOT_STARTED', 'The coupon DIWALI10 cannot be used yet.'],
    ['EXPIRED', 'The coupon DIWALI10 has ended.'],
    ['USED_UP', 'The coupon DIWALI10 has been used as often as it may be.'],
    ['ALREADY_USED', 'You have used the coupon DIWALI10 as often as one shopper may.'],
  ] as const)('says what %s means, with the discount that the API worked out', (outcome, text) => {
    expect(couponNote(coupon(outcome), 50000)).toBe(text)
    expect(text).not.toMatch(/[A-Z]{2,}_|_[A-Z]{2,}|\u2014/)
  })

  it('names the smallest goods that the coupon is for, as the API sent it', () => {
    expect(couponNote(coupon('BELOW_MINIMUM', 200000), 0)).toBe(
      'The coupon DIWALI10 is for goods of ₹2,000 or more.',
    )
    expect(couponNote(coupon('BELOW_MINIMUM'), 0)).toBe(
      'Your order is too small for the coupon DIWALI10.',
    )
  })

  it('asks for a fresh quote after a coupon that stopped working between the quote and the order', () => {
    expect(ASKS_FOR_A_FRESH_QUOTE).toContain('coupon_refused')
  })
})
