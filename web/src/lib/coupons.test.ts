import { describe, expect, it } from 'vitest'
import {
  dayInWords,
  daysInWords,
  isLarge,
  isTakenToday,
  runningInWords,
  termsInWords,
  todayInIndia,
  usedOf,
  usedOfOrders,
  usesInWords,
  type Terms,
} from './coupons'

const TEN_PERCENT: Terms = {
  kind: 'PERCENT',
  percent: 10,
  amountPaise: null,
  minimumOrderPaise: null,
  maximumDiscountPaise: null,
  startsOn: '2026-12-01',
  endsOn: null,
  totalLimit: null,
  perShopperLimit: 1,
}
const FIVE_HUNDRED_OFF: Terms = { ...TEN_PERCENT, kind: 'FIXED', percent: null, amountPaise: 50000 }

describe('the terms of a coupon in words', () => {
  it('say what it takes off, the most, and from which goods', () => {
    expect(termsInWords(TEN_PERCENT)).toBe('10% off the goods.')
    expect(termsInWords({ ...TEN_PERCENT, maximumDiscountPaise: 50000 })).toBe(
      '10% off the goods, at most ₹500.',
    )
    expect(
      termsInWords({ ...TEN_PERCENT, maximumDiscountPaise: 50000, minimumOrderPaise: 200000 }),
    ).toBe('10% off the goods, at most ₹500, for goods of ₹2,000 or more.')
    expect(termsInWords(FIVE_HUNDRED_OFF)).toBe('₹500 off the goods.')
    expect(termsInWords({ ...FIVE_HUNDRED_OFF, amountPaise: 49950 })).toBe('₹499.50 off the goods.')
  })

  it('say how often it was used, with lakh grouping', () => {
    expect(usesInWords({ uses: 1, totalLimit: null })).toBe('1 order used it, with no limit')
    expect(usesInWords({ uses: 0, totalLimit: null })).toBe('0 orders used it, with no limit')
    expect(usesInWords({ uses: 12345, totalLimit: 100000 })).toBe(
      '12,345 of 1,00,000 orders used it',
    )
  })

  it('say its days as people in India read them', () => {
    expect(dayInWords('2026-12-31')).toBe('31 December 2026')
    expect(dayInWords('not a day')).toBe('not a day')
    expect(daysInWords({ startsOn: '2026-12-01', endsOn: '2026-12-31' })).toBe(
      'From 1 December 2026 to 31 December 2026',
    )
    expect(daysInWords({ startsOn: '2026-12-01', endsOn: null })).toBe(
      'From 1 December 2026, with no end',
    )
  })
})

describe('today in India', () => {
  it('turns at midnight in India, not at midnight on the server', () => {
    expect(todayInIndia(new Date('2026-12-31T18:29:59Z'))).toBe('2026-12-31')
    expect(todayInIndia(new Date('2026-12-31T18:30:00Z'))).toBe('2027-01-01')
  })
})

describe('a large discount', () => {
  it('is half the goods or more, or ₹5,000 or more', () => {
    expect(isLarge({ ...TEN_PERCENT, percent: 49 })).toBe(false)
    expect(isLarge({ ...TEN_PERCENT, percent: 50 })).toBe(true)
    expect(isLarge({ ...FIVE_HUNDRED_OFF, amountPaise: 499999 })).toBe(false)
    expect(isLarge({ ...FIVE_HUNDRED_OFF, amountPaise: 500000 })).toBe(true)
  })
})

describe('the use of a coupon in look B (#428)', () => {
  it('gives the count and what it is of, for the column "Used"', () => {
    expect(usedOf({ uses: 38, totalLimit: 500 })).toEqual({ count: '38', of: 'of 500' })
    expect(usedOf({ uses: 125000, totalLimit: null })).toEqual({
      count: '1,25,000',
      of: 'no limit',
    })
  })

  it('says of how many orders under "Used so far"', () => {
    expect(usedOfOrders({ totalLimit: 1 })).toBe('of 1 order')
    expect(usedOfOrders({ totalLimit: 150000 })).toBe('of 1,50,000 orders')
    expect(usedOfOrders({ totalLimit: null })).toBe('orders, with no limit')
  })

  it('lets checkout take only a coupon that runs', () => {
    expect(isTakenToday({ standing: 'RUNNING' })).toBe(true)
    for (const standing of ['NOT_STARTED', 'PAUSED', 'USED_UP', 'ENDED'] as const)
      expect(isTakenToday({ standing }), standing).toBe(false)
  })

  it('counts the coupons that run, and says when none does', () => {
    expect(runningInWords(0)).toBe('None is running, so checkout takes no code today.')
    expect(runningInWords(1)).toBe('One is running.')
    expect(runningInWords(3)).toBe('3 are running.')
    expect(runningInWords(1200)).toBe('1,200 are running.')
  })
})
