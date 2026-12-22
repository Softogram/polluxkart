import { describe, expect, it } from 'vitest'
import { isSameRule, ruleInWords } from './delivery-fee'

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
