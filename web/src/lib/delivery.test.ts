import { expect, it } from 'vitest'
import { STATES } from './address'
import {
  byName,
  daysOf,
  isPincode,
  savedOf,
  sentenceOf,
  shortOf,
  slugOf,
  stateOf,
  summaryOf,
  type Estimate,
  type Rule,
  type State,
  type Zone,
} from './delivery'

const LUCKNOW: Estimate = {
  pincode: '226001',
  outcome: 'IN_DAYS',
  district: 'Lucknow',
  state: 'UTTAR_PRADESH',
  fewestDays: 2,
  mostDays: 4,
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

it('never mentions cash on delivery', () => {
  const outcomes = ['IN_DAYS', 'NOT_DELIVERED', 'NOT_DECIDED', 'UNKNOWN_PINCODE'] as const
  for (const outcome of outcomes) {
    expect(sentenceOf({ ...LUCKNOW, outcome })).not.toMatch(/cash|cod\b/i)
  }
})

it('gives each state a part of an address, and finds the state again', () => {
  for (const state of Object.keys(STATES) as State[]) {
    expect(slugOf(state)).toMatch(/^[a-z]+(-[a-z]+)*$/)
    expect(stateOf(slugOf(state))).toBe(state)
  }
  expect(slugOf('UTTAR_PRADESH')).toBe('uttar-pradesh')
})

it.each(['UTTAR_PRADESH', 'Uttar-Pradesh', 'uttar_pradesh', 'atlantis', '', 'uttar-pradesh-'])(
  'finds no state for "%s"',
  (slug) => {
    expect(stateOf(slug)).toBeNull()
  },
)

const zone = (state: State, rule: Rule, fewestDays: number | null = null, mostDays = fewestDays) =>
  ({ state, rule, fewestDays, mostDays, pincodes: 0, version: 0 }) satisfies Zone

it('sorts the zones by their names, as people look for them', () => {
  const sorted = byName([
    zone('ANDHRA_PRADESH', 'IN_DAYS', 2),
    zone('ANDAMAN_AND_NICOBAR_ISLANDS', 'NOT_DECIDED'),
    zone('ASSAM', 'NOT_DECIDED'),
  ])

  expect(sorted.map(({ state }) => state)).toEqual([
    'ANDAMAN_AND_NICOBAR_ISLANDS',
    'ANDHRA_PRADESH',
    'ASSAM',
  ])
  // In the order of the codes, and of the database, Uttarakhand comes first.
  expect(
    byName([zone('UTTARAKHAND', 'NOT_DECIDED'), zone('UTTAR_PRADESH', 'NOT_DECIDED')]).map(
      ({ state }) => state,
    ),
  ).toEqual(['UTTAR_PRADESH', 'UTTARAKHAND'])
})

it('says in a few words what shoppers read in a zone', () => {
  expect(shortOf(zone('GOA', 'IN_DAYS', 2, 4))).toBe('2 to 4 days')
  expect(shortOf(zone('GOA', 'IN_DAYS', 1, 1))).toBe('1 day')
  expect(shortOf(zone('GOA', 'NOT_DELIVERED'))).toBe('Not delivered')
  expect(shortOf(zone('GOA', 'NOT_DECIDED'))).toBe('Not decided')
})

it('tells the admin who saved what shoppers there read now', () => {
  expect(savedOf(zone('GOA', 'IN_DAYS', 2, 4))).toBe(
    'Saved. Shoppers in Goa now read that delivery takes 2 to 4 days.',
  )
  expect(savedOf(zone('LADAKH', 'NOT_DELIVERED'))).toBe(
    'Saved. Shoppers in Ladakh now read that we do not deliver there yet.',
  )
  expect(savedOf(zone('GOA', 'NOT_DECIDED'))).toBe(
    'Saved. Shoppers in Goa now read that we cannot say yet how long delivery takes.',
  )
})

it('counts the zones in a sentence, and leaves out what is none', () => {
  const states = Object.keys(STATES) as State[]
  const of = (inDays: number, notDelivered: number) =>
    summaryOf(
      states.map((state, index) =>
        index < inDays
          ? zone(state, 'IN_DAYS', 2, 4)
          : index < inDays + notDelivered
            ? zone(state, 'NOT_DELIVERED')
            : zone(state, 'NOT_DECIDED'),
      ),
    )

  expect(of(3, 1)).toBe(
    'Shoppers in 3 states read how many days delivery takes. 1 state is not delivered to. 32 states are not decided yet, and their shoppers read that we cannot say yet.',
  )
  expect(of(0, 0)).toBe(
    'No shopper reads yet how many days delivery takes. 36 states are not decided yet, and their shoppers read that we cannot say yet.',
  )
  expect(of(1, 34)).toBe(
    'Shoppers in 1 state read how many days delivery takes. 34 states are not delivered to. 1 state is not decided yet, and its shoppers read that we cannot say yet.',
  )
  expect(of(36, 0)).toBe('Shoppers in 36 states read how many days delivery takes.')
})
