import { expect, it } from 'vitest'
import type { Category, SpecField } from './category'
import { choiceInWords, choicesOf, inMonths, inPieces, textOf, withPath, type Sku } from './product'

it('names a version by its choices, in the order of the specifications', () => {
  const fields = [{ id: 'colour' }, { id: 'chip' }, { id: 'storage' }] as SpecField[]
  const options: Sku['options'] = { storage: '128 GB', colour: 'Black' }
  expect(choicesOf({ options } as Sku, fields)).toBe('Black, 128 GB')
})

it('writes each kind of value for a reader', () => {
  const nothing = { field: '1', text: null, number: null, yesNo: null }
  expect(textOf({ ...nothing, number: 6.7 }, 'inches')).toBe('6.7 inches')
  expect(textOf({ ...nothing, number: 0 }, null)).toBe('0')
  expect(textOf({ ...nothing, yesNo: false }, null)).toBe('No')
  expect(textOf({ ...nothing, text: 'OLED' }, null)).toBe('OLED')
})

it('reads a value from an address in the same words', () => {
  expect(choiceInWords({ kind: 'NUMBER', unit: 'inches' }, '6.7')).toBe('6.7 inches')
  expect(choiceInWords({ kind: 'NUMBER', unit: null }, '0')).toBe('0')
  expect(choiceInWords({ kind: 'YES_NO' }, 'false')).toBe('No')
  expect(choiceInWords({ kind: 'YES_NO' }, 'true')).toBe('Yes')
  expect(choiceInWords({ kind: 'TEXT' }, 'true')).toBe('true')
})

it('knows that one is not many', () => {
  expect([1, 12].map(inMonths)).toEqual(['1 month', '12 months'])
  expect([1, 2].map(inPieces)).toEqual(['1 piece', '2 pieces'])
})

it('names a category inside another one with both', () => {
  const audio = { id: '1', name: 'Audio', parent: null } as Category
  const earbuds = { id: '2', name: 'Earbuds', parent: '1' } as Category
  expect(withPath([earbuds, audio])).toEqual([
    { id: '1', path: 'Audio' },
    { id: '2', path: 'Audio / Earbuds' },
  ])
})
