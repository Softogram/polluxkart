import { describe, expect, it } from 'vitest'
import { moneyAfterSendBack, offered } from './admin-ship'

// W2 of docs/design/test/issue-149-pack-and-ship.md
it('offers for a new parcel only the couriers that the shop offers, in the order of the list', () => {
  expect(
    offered([
      { id: 'town', name: 'Town Post', status: 'OFFERED' },
      { id: 'old', name: 'Old Post', status: 'HIDDEN' },
      { id: 'swift', name: 'Swift Couriers', status: 'OFFERED' },
    ]).map(({ name }) => name),
  ).toEqual(['Town Post', 'Swift Couriers'])
  expect(offered([{ id: 'old', name: 'Old Post', status: 'HIDDEN' }])).toEqual([])
})

// W2 of docs/design/test/issue-152-returned-to-origin.md
describe('what the dialog before a parcel is recorded as come back says of the money', () => {
  it("names the API's own amount of an order paid online, delivery included, and where it goes back", () => {
    expect(moneyAfterSendBack({ paymentMethod: 'ONLINE', refundIfSentBackPaise: 6_004_750 })).toBe(
      '₹60,047.50 goes back to the shopper, delivery included, to the account or card that paid it.',
    )
  })

  it('names no amount for an order in cash, whatever the API says', () => {
    for (const refundIfSentBackPaise of [0, null, undefined]) {
      expect(moneyAfterSendBack({ paymentMethod: 'CASH_ON_DELIVERY', refundIfSentBackPaise })).toBe(
        'It was to be paid in cash on delivery, so nothing goes back.',
      )
    }
  })

  it('names no amount for an order online of which Razorpay took nothing', () => {
    for (const refundIfSentBackPaise of [0, null]) {
      expect(moneyAfterSendBack({ paymentMethod: 'ONLINE', refundIfSentBackPaise })).toBe(
        'Razorpay took no money for it, so nothing goes back.',
      )
    }
  })
})
