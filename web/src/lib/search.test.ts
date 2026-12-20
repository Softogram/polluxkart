import { expect, it } from 'vitest'
import { searchedText } from './search'

it.each([
  ['galaxy', 'galaxy'],
  ['  galaxy a56 ', 'galaxy a56'],
  ['', ''],
  [null, ''],
  [undefined, ''],
  ['a'.repeat(101), 'a'.repeat(100)],
])('reads %j as %j', (typed, text) => {
  expect(searchedText(typed)).toBe(text)
})

it('never ends in the middle of an emoji, which no address can hold', () => {
  const text = searchedText(`${'a'.repeat(99)}📱`)

  expect(text).toHaveLength(100)
  expect(() => encodeURIComponent(text)).not.toThrow()
})
