import { describe, expect, it } from 'vitest'
import { GALAXY } from '@/test/product'
import {
  choicesOf,
  fullName,
  otherVersions,
  pageOfProduct,
  picturesOf,
  versionFor,
} from './product-page'

const [BLACK_128, GREEN_256, BLACK_256] = GALAXY.versions as [
  (typeof GALAXY.versions)[0],
  (typeof GALAXY.versions)[0],
  (typeof GALAXY.versions)[0],
]

describe('the address of a version', () => {
  it('holds its choices, also one with a comma in it', () => {
    const address = pageOfProduct('galaxy', choicesOf(GALAXY, GREEN_256))

    expect(address).toBe('/p/galaxy?spec=colour%3AGreen%2C+matte&spec=storage%3A256+GB')
    expect(pageOfProduct('galaxy')).toBe('/p/galaxy')
    expect(pageOfProduct('galaxy', [])).toBe('/p/galaxy')
  })

  it.each(GALAXY.versions)('opens exactly that version again (%j)', (version) => {
    const address = new URL(pageOfProduct('galaxy', choicesOf(GALAXY, version)), 'https://x')

    expect(versionFor(GALAXY, address.searchParams.getAll('spec'))).toBe(version)
  })

  it.each([
    ['nothing', [], BLACK_128],
    ['what we never sold', ['colour:Pink', 'size:XL', 'nonsense', ''], BLACK_128],
    ['one choice of two', ['storage:256 GB'], GREEN_256],
    ['two colours, as a list can ask', ['colour:Green, matte', 'colour:Black'], BLACK_128],
    ['a pair that does not exist', ['colour:Green, matte', 'storage:128 GB'], BLACK_128],
  ])('opens the cheapest that fits best when it asks for %s', (_, asked, version) => {
    expect(versionFor(GALAXY, asked)).toBe(version)
  })
})

describe('the other versions', () => {
  it('keep the rest of what somebody has chosen', () => {
    expect(otherVersions(GALAXY, BLACK_256, 'colour')).toEqual([
      { value: 'Black', version: BLACK_256, changed: [] },
      { value: 'Green, matte', version: GREEN_256, changed: [] },
    ])
    expect(otherVersions(GALAXY, BLACK_128, 'storage')).toEqual([
      { value: '128 GB', version: BLACK_128, changed: [] },
      { value: '256 GB', version: BLACK_256, changed: [] },
    ])
  })

  it('say what else changes when a combination does not exist', () => {
    expect(otherVersions(GALAXY, BLACK_128, 'colour')[1]).toEqual({
      value: 'Green, matte',
      version: GREEN_256,
      changed: ['256 GB'],
    })
    expect(otherVersions(GALAXY, GREEN_256, 'storage')[0]).toEqual({
      value: '128 GB',
      version: BLACK_128,
      changed: ['Black'],
    })
  })

  // Its category began to ask for the storage later.
  it('lead to one that has no choice, and back again', () => {
    const old = { ...BLACK_128, options: { colour: 'Black' }, pricePaise: 4000000 }
    const product = { ...GALAXY, versions: [BLACK_256, old] }

    const [large, other] = otherVersions(product, BLACK_256, 'storage')

    expect(large).toMatchObject({ value: '256 GB', version: BLACK_256 })
    expect(other).toEqual({ value: undefined, version: old, changed: [] })
    expect(choicesOf(product, old)).toEqual(['colour:Black', 'storage:'])
    expect(versionFor(product, choicesOf(product, old))).toBe(old)
    expect(versionFor(product, [])).toBe(BLACK_256)
    expect(otherVersions(product, old, 'storage')[0]).toEqual({
      value: '256 GB',
      version: BLACK_256,
      changed: [],
    })
  })
})

describe('the pictures', () => {
  const altsOf = (shown: ReturnType<typeof picturesOf>) => shown.pictures.map(({ alt }) => alt)

  it('begin with those of the version, and show no other one', () => {
    expect(altsOf(picturesOf(GALAXY, BLACK_128))).toEqual(['In black', 'The box'])
    expect(altsOf(picturesOf(GALAXY, GREEN_256))).toEqual(['In green', 'The box'])
    expect(picturesOf(GALAXY, GREEN_256).areOfOthers).toBe(false)
  })

  it('are those of others when the version has none', () => {
    const green = GALAXY.pictures.filter(({ value }) => value === 'Green, matte')

    const shown = picturesOf({ ...GALAXY, pictures: green }, BLACK_128)

    expect(altsOf(shown)).toEqual(['In green'])
    expect(shown.areOfOthers).toBe(true)
  })
})

it('names the brand once', () => {
  expect(fullName(GALAXY)).toBe('Samsung Galaxy A56')
  expect(fullName({ ...GALAXY, name: 'SAMSUNG Galaxy A56' })).toBe('SAMSUNG Galaxy A56')
})
