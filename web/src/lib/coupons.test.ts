import { describe, expect, it } from 'vitest'
import {
  dayInWords,
  daysInWords,
  isLarge,
  termsInWords,
  todayInIndia,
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
