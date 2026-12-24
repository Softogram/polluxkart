import { describe, expect, it } from 'vitest'
import { moneyAfterCancelling } from './cancel-order'

// W2 of docs/design/test/issue-137-shopper-cancels-before-packing.md
describe('what the question before a cancel says of the money', () => {
  const total = 6004750

  it('names all of what was paid online, and where it goes back', () => {
    expect(
      moneyAfterCancelling({
        paymentMethod: 'ONLINE',
        paymentStatus: 'CAPTURED',
        totalPaise: total,
      }),
    ).toBe(
      'We give back all ₹60,047.50 to the account or card that you paid with. Your bank shows it within 7 working days.',
    )
  })

  it('names no amount for an order that was not paid', () => {
    for (const paymentStatus of ['AWAITING', 'FAILED'] as const) {
      expect(
        moneyAfterCancelling({ paymentMethod: 'ONLINE', paymentStatus, totalPaise: total }),
      ).toBe(
        'It is not paid yet. If money left your account for this order, it goes back to you by itself.',
      )
    }
  })

  it('asks no money of an order to be paid in cash', () => {
    expect(
      moneyAfterCancelling({
        paymentMethod: 'CASH_ON_DELIVERY',
        paymentStatus: 'COD_PENDING',
        totalPaise: total,
      }),
    ).toBe('It was to be paid in cash on delivery, so you pay nothing.')
  })
})
