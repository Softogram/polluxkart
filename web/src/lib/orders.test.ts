import { expect, it } from 'vitest'
import { confirmationOf, dayOf, headingOf } from './orders'

it('leads to the page of an order by its number', () => {
  expect(confirmationOf('PK2612-00042')).toBe('/orders/PK2612-00042/confirmation')
  // Whatever stands in an address of the page, it stays one part of it.
  expect(confirmationOf('a/../b?c')).toBe('/orders/a%2F..%2Fb%3Fc/confirmation')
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
  ] as const)
    expect(headingOf({ status })).toBe('Thank you, your order is placed')
})
