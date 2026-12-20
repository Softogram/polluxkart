import { expect, it } from 'vitest'
import { afterIt, causesFor, inUnits, signed, whatHappened, type StockLine } from './stock'

const line = (more: Partial<StockLine>): StockLine => ({
  id: 'm1',
  at: '2026-12-21T05:00:00Z',
  reason: 'RECEIPT',
  cause: null,
  changeOnHand: 10,
  changeReserved: 0,
  onHandAfter: 10,
  reservedAfter: 0,
  admin: 'a1',
  order: null,
  note: null,
  ...more,
})

it('says what happened in the words of the shop', () => {
  expect(whatHappened(line({}))).toBe('Received')
  expect(whatHappened(line({ reason: 'ADJUSTMENT', cause: 'DAMAGED' }))).toBe('Adjusted: damaged')
  expect(whatHappened(line({ reason: 'ADJUSTMENT', cause: 'COUNT_CORRECTION' }))).toBe(
    'Adjusted: counting correction',
  )
  expect(whatHappened(line({ reason: 'RESERVE' }))).toBe('Held for an order')
})

it('writes a change with its sign, and a minus that screen readers read', () => {
  expect(signed(10)).toBe('+10')
  expect(signed(-2)).toBe('\u22122')
  expect(signed(0)).toBe('0')
  expect(inUnits(1)).toBe('1 unit')
  expect(inUnits(2)).toBe('2 units')
})

it('names what is held only when something is', () => {
  expect(afterIt(line({ onHandAfter: 8 }))).toBe('8')
  expect(afterIt(line({ onHandAfter: 8, reservedAfter: 3 }))).toBe('8, 3 held')
})

it('offers damage and loss only for units that are gone', () => {
  expect(causesFor(true)).toEqual(['DAMAGED', 'LOST', 'COUNT_CORRECTION', 'OTHER'])
  expect(causesFor(false)).toEqual(['COUNT_CORRECTION', 'OTHER'])
})
