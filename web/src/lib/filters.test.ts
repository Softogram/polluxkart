import { expect, it } from 'vitest'
import { filtersIn } from './filters'

const KNOWN = { brand: '', sort: 'popular', page: '1' }
const asText = (given: Parameters<typeof filtersIn>[0]) => filtersIn(given, KNOWN).toString()

it('gives one text for the same filters in any order', () => {
  expect(asText({ sort: 'price', brand: ['samsung', 'apple'] })).toBe(
    'brand=apple&brand=samsung&sort=price',
  )
  expect(asText({ brand: ['apple', 'samsung'], sort: 'price' })).toBe(
    'brand=apple&brand=samsung&sort=price',
  )
})

it('leaves out what changes nothing', () => {
  expect(asText({ brand: ['', 'apple', 'apple'], sort: 'popular', page: '1' })).toBe('brand=apple')
  expect(asText({ brand: undefined })).toBe('')
})

// Every advert adds its own. Each would otherwise make the API answer the same question again.
it('leaves out what the page does not know', () => {
  expect(asText({ utm_source: 'whatsapp', fbclid: 'x1', brand: 'apple' })).toBe('brand=apple')
  expect(asText({ constructor: 'x' })).toBe('')
})
