// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import type { ShownOrder } from '@/lib/orders'
import { WAITING } from '@/test/orders'
import { NOT_NOW, PayNow } from './PayNow'

afterEach(cleanup)

const show = (order: Partial<ShownOrder> = {}) =>
  render(<PayNow order={{ ...WAITING, ...order }} />)
const text = () => document.body.textContent ?? ''

// W1
it('offers to pay an order that waits, and says until when in India', () => {
  show({ payBefore: '2026-12-23T05:10:00Z' })

  expect(text()).toContain('Your order waits for its payment until 10:40 am.')
  const pay = screen.getByRole('link', { name: 'Pay now' })
  expect(pay.getAttribute('href')).toBe('/orders/PK2612-00043/pay')
  expect(screen.getAllByRole('link')).toHaveLength(1)
})

// W1: the time is the order's own, never one worked out from when it was placed.
it('takes the time from the answer alone', () => {
  show({ placedAt: '2026-12-23T05:10:00Z', payBefore: '2026-12-23T06:00:00Z' })

  expect(text()).toContain('until 11:30 am.')
})

// W2
it.each(['BEING_CHECKED', 'TOO_LATE', 'ATTEMPTS_USED_UP'] as const)(
  'says why an order that waits cannot be paid now: %s',
  (payNow) => {
    show({ payNow })

    expect(text()).toBe(NOT_NOW[payNow])
    expect(screen.queryByRole('link')).toBeNull()
    expect(text()).not.toContain('Pay now')
  },
)

// W2: the sentences of the design, each its own.
it('says each reason in its own words, and never offers to pay twice', () => {
  expect(NOT_NOW).toEqual({
    BEING_CHECKED: 'We have a payment for this order and are checking it. Please do not pay again.',
    TOO_LATE:
      'The time to pay for this order is over. Unless a payment reached us in time, we cancel the order, and nothing is charged.',
    ATTEMPTS_USED_UP:
      'This order was tried too often to be paid again. Unless a payment reached us in time, we cancel the order when its time to pay is over.',
  })
})

// W3
it('shows nothing for an order that does not wait for a payment', () => {
  const { container } = show({ payNow: 'NOT_WAITING', payBefore: null, status: 'CONFIRMED' })

  expect(container.innerHTML).toBe('')
})

// W4
it('leads to the pay page of exactly this order, its number escaped', () => {
  show({ number: 'PK2612-00043/../x?y' })

  expect(screen.getByRole('link', { name: 'Pay now' }).getAttribute('href')).toBe(
    '/orders/PK2612-00043%2F..%2Fx%3Fy/pay',
  )
})
