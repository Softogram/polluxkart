import { describe, expect, it } from 'vitest'
import { comparisonOf, differ, productsIn } from './compare'

describe('the address of a comparison', () => {
  it('keeps the order in which somebody chose', () => {
    const address = comparisonOf(['nord-5', 'galaxy-a56'])

    expect(address).toBe('/compare?product=nord-5&product=galaxy-a56')
    const product = new URLSearchParams(address.split('?')[1]).getAll('product')
    expect(productsIn({ product })).toEqual(['nord-5', 'galaxy-a56'])
    expect(comparisonOf([])).toBe('/compare')
  })

  it.each([
    [undefined, []],
    ['', []],
    ['a', ['a']],
    [
      ['b', 'a', '', 'b'],
      ['b', 'a'],
    ],
  ])('names each product once (%j)', (product, products) => {
    expect(productsIn({ product, utm_source: 'whatsapp' })).toEqual(products)
  })
})

describe('products differ', () => {
  it.each([
    [[['6.7'], ['6.1']], true],
    [[['6.7'], ['6.7']], false],
    [[['128 GB', '256 GB'], ['128 GB']], true],
    // Two choices, or one with a comma in it.
    [[['Green', 'matte'], ['Green,matte']], true],
    // Nobody can know whether these differ.
    [[['6.7'], []], false],
    [[[], []], false],
    [[['6.7'], [], ['6.1']], true],
    [[[2999900], [3199900]], true],
    [[[2999900], [2999900]], false],
  ])('%j: %s', (values, expected) => {
    expect(differ(values)).toBe(expected)
  })
})
