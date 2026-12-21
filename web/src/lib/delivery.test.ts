import { expect, it } from 'vitest'
import { cashOf, daysOf, isPincode, sentenceOf, shortOf, type Estimate } from './delivery'

const LUCKNOW: Estimate = {
  pincode: '226001',
  outcome: 'IN_DAYS',
  district: 'Lucknow',
  state: 'UTTAR_PRADESH',
  fewestDays: 2,
  mostDays: 4,
  cashOnDelivery: true,
}

it.each([
  ['226001', true],
  ['110001', true],
  ['999999', true],
  ['22600', false],
  ['2260011', false],
  ['022600', false],
  ['22600a', false],
  ['226 001', false],
  ['', false],
  ['२२६००१', false],
])('takes %s as a pincode: %s', (text, expected) => {
  expect(isPincode(text)).toBe(expected)
})

it.each([
  [1, 1, '1 day'],
  [3, 3, '3 days'],
  [2, 4, '2 to 4 days'],
  [1, 30, '1 to 30 days'],
])('says %i and %i as "%s"', (fewest, most, expected) => {
  expect(daysOf(fewest, most)).toBe(expected)
})

it('says each answer in one sentence, with the district and the state', () => {
  expect(sentenceOf(LUCKNOW)).toBe('Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.')
  expect(sentenceOf({ ...LUCKNOW, fewestDays: 1, mostDays: 1 })).toBe(
    'Delivery to Lucknow, Uttar Pradesh in 1 day.',
  )
  expect(sentenceOf({ ...LUCKNOW, fewestDays: 3, mostDays: 3 })).toBe(
    'Delivery to Lucknow, Uttar Pradesh in 3 days.',
  )
  const none = { fewestDays: null, mostDays: null }
  expect(sentenceOf({ ...LUCKNOW, ...none, outcome: 'NOT_DELIVERED' })).toBe(
    'We do not deliver to Lucknow, Uttar Pradesh yet. Try another address.',
  )
  expect(sentenceOf({ ...LUCKNOW, ...none, outcome: 'NOT_DECIDED' })).toBe(
    'We cannot say yet how long delivery to Lucknow, Uttar Pradesh takes.',
  )
  expect(
    sentenceOf({ ...LUCKNOW, ...none, outcome: 'UNKNOWN_PINCODE', district: null, state: null }),
  ).toBe('We do not know the pincode 226001. Check it, or try another address.')
})

it('never mentions cash on delivery in the sentence about days', () => {
  const outcomes = ['IN_DAYS', 'NOT_DELIVERED', 'NOT_DECIDED', 'UNKNOWN_PINCODE'] as const
  for (const outcome of outcomes) {
    expect(sentenceOf({ ...LUCKNOW, outcome })).not.toMatch(/cash|cod\b/i)
  }
})

it('says that Cash on Delivery is available only where the shop delivers and offers it', () => {
  expect(cashOf(LUCKNOW)).toBe('Cash on Delivery is available.')
  expect(cashOf({ ...LUCKNOW, cashOnDelivery: false })).toBeNull()
  // The API never sends both, and the page still says nothing then.
  for (const outcome of ['NOT_DELIVERED', 'NOT_DECIDED', 'UNKNOWN_PINCODE'] as const) {
    expect(cashOf({ ...LUCKNOW, outcome })).toBeNull()
  }
})

it('says in a few words what shoppers of an area read', () => {
  expect(shortOf({ rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 })).toBe('2 to 4 days')
  expect(shortOf({ rule: 'IN_DAYS', fewestDays: 1, mostDays: 1 })).toBe('1 day')
  expect(shortOf({ rule: 'NOT_DELIVERED' })).toBe('Not delivered')
  expect(shortOf({ rule: 'NOT_DECIDED', fewestDays: null, mostDays: null })).toBe('Not decided')
})
