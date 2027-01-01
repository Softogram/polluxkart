import { describe, expect, it } from 'vitest'
import {
  aboveTheLimit,
  areasWithCash,
  cashHint,
  cashRefusedNotes,
  isOfferedHere,
  isSameRule,
  ruleInWords,
  tilesOf,
  type Cash,
} from './cash-on-delivery'

const NEW_SHOP = { mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0 }
const CASH: Cash = { ...NEW_SHOP, refusals: [], openOrders: 0 }

describe('the rule of cash on delivery in words', () => {
  it('says it as a new shop has it', () => {
    expect(ruleInWords(NEW_SHOP)).toBe(
      'Orders of up to ₹50,000 may be paid in cash. A shopper may have 2 orders on their way at once that they pay in cash. Paying in cash costs nothing more.',
    )
  })

  it('says one order at a time, and a fee with its paise', () => {
    expect(ruleInWords({ mostTotalPaise: 2500000, openOrdersMost: 1, feePaise: 4950 })).toBe(
      'Orders of up to ₹25,000 may be paid in cash. A shopper may have 1 order on its way at a time that they pay in cash. Paying in cash adds ₹49.50 to an order.',
    )
  })

  it('writes lakhs as people in India write them', () => {
    expect(ruleInWords({ ...NEW_SHOP, mostTotalPaise: 19999999, openOrdersMost: 1 })).toContain(
      'up to ₹1,99,999.99 may',
    )
  })

  it('knows the same rule, and any change of a part', () => {
    expect(isSameRule(NEW_SHOP, { ...NEW_SHOP })).toBe(true)
    expect(isSameRule(NEW_SHOP, { ...NEW_SHOP, mostTotalPaise: 5000001 })).toBe(false)
    expect(isSameRule(NEW_SHOP, { ...NEW_SHOP, openOrdersMost: 3 })).toBe(false)
    expect(isSameRule(NEW_SHOP, { ...NEW_SHOP, feePaise: 1 })).toBe(false)
  })
})

describe('cash at the checkout', () => {
  it('names the fee in the hint only when there is one', () => {
    expect(cashHint(0)).toBe('Pay the courier when the parcel comes.')
    expect(cashHint(4900)).toBe(
      'Pay the courier when the parcel comes. ₹49 more for paying in cash.',
    )
  })

  it('says each limit in place of the choice, and nothing where the area offers no cash', () => {
    expect(cashRefusedNotes(CASH)).toEqual([])
    expect(cashRefusedNotes({ ...CASH, refusals: ['CASH_NOT_OFFERED'] })).toEqual([])
    expect(
      cashRefusedNotes({
        ...CASH,
        refusals: ['CASH_ABOVE_LIMIT', 'CASH_ORDERS_AT_LIMIT'],
        openOrders: 2,
      }),
    ).toEqual([
      'Cash on Delivery is for orders up to ₹50,000. Please pay online.',
      'You have 2 orders on their way that you pay in cash, which is the most at once. Please pay online, or order again once one has come.',
    ])
  })

  it('says one order, and an order above the most after an admin lowered it', () => {
    expect(
      cashRefusedNotes({
        ...CASH,
        refusals: ['CASH_ORDERS_AT_LIMIT'],
        openOrdersMost: 1,
        openOrders: 1,
      }),
    ).toEqual([
      'You have 1 order on its way that you pay in cash, which is the most at once. Please pay online, or order again once one has come.',
    ])
    expect(
      cashRefusedNotes({
        ...CASH,
        refusals: ['CASH_ORDERS_AT_LIMIT'],
        openOrdersMost: 1,
        openOrders: 3,
      }),
    ).toEqual([
      'You have 3 orders on their way that you pay in cash, and the most at once is 1. Please pay online, or order again once one has come.',
    ])
  })

  it('knows where the area offers cash, whatever the limits say', () => {
    expect(isOfferedHere(CASH)).toBe(true)
    expect(isOfferedHere({ ...CASH, refusals: ['CASH_ABOVE_LIMIT'] })).toBe(true)
    expect(isOfferedHere({ ...CASH, refusals: ['CASH_NOT_OFFERED'] })).toBe(false)
  })
})

describe('the tiles of the rule now (look B of #428)', () => {
  it('shows the three numbers of the rule, in the order of the questions', () => {
    expect(tilesOf(NEW_SHOP)).toEqual([
      { label: 'One order, at most', value: '₹50,000', kind: 'most' },
      { label: 'On their way at once', value: '2 orders', kind: 'atOnce' },
      { label: 'Fee for paying in cash', value: 'None', kind: 'fee' },
    ])
  })

  it('says one order as one, and a fee as its amount', () => {
    const tiles = tilesOf({ mostTotalPaise: 2500000, openOrdersMost: 1, feePaise: 4900 })
    expect(tiles.map(({ value }) => value)).toEqual(['₹25,000', '1 order', '₹49'])
  })
})

describe('how many areas offer cash', () => {
  it('counts them, and says when none does yet', () => {
    expect(areasWithCash(0)).toBe('None of your areas offers it yet.')
    expect(areasWithCash(1)).toBe('1 of your areas offers it.')
    expect(areasWithCash(3)).toBe('3 of your areas offer it.')
  })
})

describe('the highest total of cash', () => {
  it('needs only the highest total, and ends with what the shopper can do', () => {
    expect(aboveTheLimit({ mostTotalPaise: 2500000 }, 'Pay online instead.')).toBe(
      'Cash on Delivery is for orders up to ₹25,000. Pay online instead.',
    )
  })
})
