import { describe, expect, it } from 'vitest'
import { fewerThan, isLow, nameOf, orderIn, sorted, summaryOf, type LowVersion } from './low-stock'

const version = (code: string, available: number, more: Partial<LowVersion> = {}): LowVersion => ({
  sku: code.toLowerCase(),
  code,
  product: 'p1',
  productName: 'Galaxy A56',
  choices: '',
  onHand: available,
  reserved: 0,
  available,
  ...more,
})

describe('a version that runs low', () => {
  it('is at the limit or below, and one above is not', () => {
    expect(isLow(2, 3)).toBe(true)
    expect(isLow(3, 3)).toBe(true)
    expect(isLow(4, 3)).toBe(false)
    expect(isLow(0, 0)).toBe(true)
    expect(isLow(1, 0)).toBe(false)
  })
})

describe('the order of the list', () => {
  const list = [
    version('B2', 2, { productName: 'Buds' }),
    version('A3', 3, { productName: 'Galaxy A56', choices: 'Blue' }),
    version('A0', 0, { productName: 'Galaxy A56', choices: 'Black' }),
    version('C0', 0, { productName: 'Charger' }),
  ]

  it('puts what is out of stock first, and then the fewest', () => {
    expect(sorted(list, 'fewest').map(({ code }) => code)).toEqual(['C0', 'A0', 'B2', 'A3'])
  })

  it('can go by the name of the product and the version', () => {
    expect(sorted(list, 'name').map(({ code }) => code)).toEqual(['B2', 'C0', 'A0', 'A3'])
  })

  it('ends with the code, so that the pages never shuffle', () => {
    // Their ids are the other way round, so only the code can put them in this order.
    const twins = [version('X2', 1, { sku: 'a' }), version('X1', 1, { sku: 'b' })]

    expect(sorted(twins, 'fewest').map(({ code }) => code)).toEqual(['X1', 'X2'])
    expect(sorted(twins, 'name').map(({ code }) => code)).toEqual(['X1', 'X2'])
  })

  it('puts the versions of one product in the order of their choices, not of their codes', () => {
    const colours = [version('A1', 2, { choices: 'Blue' }), version('A2', 2, { choices: 'Black' })]

    expect(sorted(colours, 'name').map(({ choices }) => choices)).toEqual(['Black', 'Blue'])
    expect(sorted(colours, 'fewest').map(({ choices }) => choices)).toEqual(['Black', 'Blue'])
  })

  it('leaves the list that it was given as it was', () => {
    const before = list.map(({ code }) => code)

    sorted(list, 'fewest')

    expect(list.map(({ code }) => code)).toEqual(before)
  })

  it('knows only its own names, and goes by the fewest otherwise', () => {
    expect(orderIn('name')).toBe('name')
    expect(orderIn('fewest')).toBe('fewest')
    expect(orderIn(null)).toBe('fewest')
    expect(orderIn('price')).toBe('fewest')
    expect(orderIn('toString')).toBe('fewest')
  })
})

describe('what the page says', () => {
  it('names a version by its product and its choices', () => {
    expect(nameOf({ productName: 'Galaxy A56', choices: 'Black, 128 GB' })).toBe(
      'Galaxy A56 (Black, 128 GB)',
    )
    expect(nameOf({ productName: 'USB-C cable', choices: '' })).toBe('USB-C cable')
  })

  it('counts what is out of stock apart from what runs low', () => {
    expect(summaryOf([version('A', 0)])).toBe('One version is out of stock.')
    expect(summaryOf([version('A', 0), version('B', 0)])).toBe('2 versions are out of stock.')
    expect(summaryOf([version('A', 1)])).toBe('One version runs low.')
    expect(summaryOf([version('A', 1), version('B', 3)])).toBe('2 versions run low.')
    expect(summaryOf([version('A', 0), version('B', 3)])).toBe(
      'One version is out of stock, and 1 more runs low.',
    )
    expect(summaryOf([version('A', 0), version('B', 0), version('C', 1), version('D', 2)])).toBe(
      '2 versions are out of stock, and 2 more run low.',
    )
  })

  it('says what the limit means', () => {
    expect(fewerThan(3)).toBe('3 or fewer')
    expect(fewerThan(0)).toBe('none')
  })
})
