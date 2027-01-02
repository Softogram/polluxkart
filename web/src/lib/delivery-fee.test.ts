import { describe, expect, it } from 'vitest'
import { checkoutLinesOf, freeFromNote, isSameRule, ruleInWords, tilesOf } from './delivery-fee'

describe('the rule of the delivery fee in words', () => {
  it('says it for every kind of rule that admins can set', () => {
    expect(ruleInWords({ feePaise: 0, freeFromPaise: null })).toBe(
      'Delivery is free for every order.',
    )
    expect(ruleInWords({ feePaise: 4900, freeFromPaise: null })).toBe(
      'Every order pays ₹49 for delivery.',
    )
    expect(ruleInWords({ feePaise: 4900, freeFromPaise: 50000 })).toBe(
      'Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free.',
    )
  })

  it('writes paise and lakhs as people in India write them', () => {
    expect(ruleInWords({ feePaise: 4950, freeFromPaise: 15000000 })).toBe(
      'Orders below ₹1,50,000 pay ₹49.50 for delivery. Orders of ₹1,50,000 or more are delivered free.',
    )
  })

  it('says that delivery is free when the fee is nothing, whatever the value', () => {
    expect(ruleInWords({ feePaise: 0, freeFromPaise: 50000 })).toBe(
      'Delivery is free for every order.',
    )
  })

  it('knows a rule that charges the same, also when "free from" is missing or null', () => {
    expect(isSameRule({ feePaise: 4900 }, { feePaise: 4900, freeFromPaise: null })).toBe(true)
    expect(
      isSameRule(
        { feePaise: 4900, freeFromPaise: 50000 },
        { feePaise: 4900, freeFromPaise: 50000 },
      ),
    ).toBe(true)
    expect(
      isSameRule(
        { feePaise: 4900, freeFromPaise: 50000 },
        { feePaise: 4900, freeFromPaise: 50001 },
      ),
    ).toBe(false)
    expect(isSameRule({ feePaise: 4900 }, { feePaise: 4901 })).toBe(false)
    expect(isSameRule({ feePaise: 4900 }, { feePaise: 4900, freeFromPaise: 50000 })).toBe(false)
  })
})

describe('the tiles of the rule now (look B of #428)', () => {
  it('shows one tile when every order pays the same, and two when big orders go free', () => {
    expect(tilesOf({ feePaise: 0, freeFromPaise: null })).toEqual([
      { label: 'Every order', value: 'Free', isFree: true },
    ])
    expect(tilesOf({ feePaise: 4900, freeFromPaise: null })).toEqual([
      { label: 'Every order', value: '₹49', isFree: false },
    ])
    expect(tilesOf({ feePaise: 4900, freeFromPaise: 49900 })).toEqual([
      { label: 'Below ₹499', value: '₹49', isFree: false },
      { label: '₹499 or more', value: 'Free', isFree: true },
    ])
  })

  it('keeps free delivery free, whatever value a free rule also names', () => {
    expect(tilesOf({ feePaise: 0, freeFromPaise: 49900 })).toEqual([
      { label: 'Every order', value: 'Free', isFree: true },
    ])
  })

  it('writes lakhs as India does', () => {
    expect(tilesOf({ feePaise: 15000, freeFromPaise: 15000000 })[1]!.label).toBe(
      '₹1,50,000 or more',
    )
  })
})

describe('the line of checkout under each part of the rule', () => {
  it('shows only the amounts of the rule, and no sum', () => {
    expect(checkoutLinesOf({ feePaise: 4900, freeFromPaise: 49900 })).toEqual([
      {
        when: 'Goods below ₹499',
        delivery: '₹49',
        note: 'Free delivery on orders of ₹499 or more.',
      },
      {
        when: 'Goods of ₹499 or more',
        delivery: 'Free',
        note: 'Free delivery on orders of ₹499 or more.',
      },
    ])
  })

  it('has no sentence when no value makes delivery free', () => {
    expect(checkoutLinesOf({ feePaise: 4900, freeFromPaise: null })).toEqual([
      { when: 'Every order', delivery: '₹49', note: null },
    ])
    expect(checkoutLinesOf({ feePaise: 0 })).toEqual([
      { when: 'Every order', delivery: 'Free', note: null },
    ])
  })

  it('says the sentence as checkout does, and nothing without a value', () => {
    expect(freeFromNote(150000)).toBe('Free delivery on orders of ₹1,500 or more.')
    expect(freeFromNote(null)).toBeNull()
    expect(freeFromNote(undefined)).toBeNull()
  })
})
