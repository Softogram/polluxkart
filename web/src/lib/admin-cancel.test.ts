import { describe, expect, it } from 'vitest'
import { moneyAfterAdminCancel } from './admin-cancel'

// W2 of docs/design/test/issue-153-admin-cancels-with-refund.md
describe('what the dialog before an admin cancels says of the money', () => {
  it("names the API's own amount of an order paid online, and where it goes back", () => {
    expect(
      moneyAfterAdminCancel({ paymentMethod: 'ONLINE', refundIfCancelledPaise: 6_004_750 }),
    ).toBe('₹60,047.50 goes back to the shopper, to the account or card that paid it.')
  })

  it('names no amount for an order in cash, whatever the API says', () => {
    for (const refundIfCancelledPaise of [0, null, undefined]) {
      expect(
        moneyAfterAdminCancel({ paymentMethod: 'CASH_ON_DELIVERY', refundIfCancelledPaise }),
      ).toBe('It was to be paid in cash on delivery, so nothing goes back.')
    }
  })

  it('names no amount for an order online of which Razorpay took nothing', () => {
    for (const refundIfCancelledPaise of [0, null]) {
      expect(moneyAfterAdminCancel({ paymentMethod: 'ONLINE', refundIfCancelledPaise })).toBe(
        'Razorpay took no money for it, so nothing goes back.',
      )
    }
  })
})
