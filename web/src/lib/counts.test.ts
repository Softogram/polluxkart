import { expect, it } from 'vitest'
import { countOf } from './counts'

// N1 of docs/design/test/issue-437-category-tiles.md.

it('writes a number as India does, with its word for one or for many', () => {
  expect(countOf(1, 'product')).toBe('1 product')
  expect(countOf(0, 'product')).toBe('0 products')
  expect(countOf(14, 'product')).toBe('14 products')
  expect(countOf(1_20_000, 'product')).toBe('1,20,000 products')
  expect(countOf(2, 'more', 'more')).toBe('2 more')
})
