// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { readAgain } from '@/lib/chosen-to-compare'
import { standInApi } from '@/test/api'
import { PHONE, type Card } from '@/test/product-list'
import ComparePage from './page'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
}))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))

afterEach(() => {
  cleanup()
  sessionStorage.clear()
  readAgain()
})

type Comparison = components['schemas']['ComparisonView']

const NORD: Card = {
  ...PHONE,
  slug: 'oneplus-nord-5',
  name: 'Nord 5',
  brand: 'OnePlus',
  countryOfOrigin: 'CN',
  pricePaise: 3199950,
  severalPrices: false,
}
const CMF: Card = { ...NORD, slug: 'cmf-phone-2', name: 'Phone 2', brand: 'CMF' }

const TWO: Comparison = {
  products: [PHONE, NORD],
  specifications: [
    { group: 'Display', label: 'Size', kind: 'NUMBER', unit: 'inches', values: [['6.7'], ['6.1']] },
    { group: 'General', label: '5G', kind: 'YES_NO', unit: null, values: [['true'], ['true']] },
    { group: 'Display', label: 'Panel', kind: 'TEXT', unit: null, values: [['AMOLED'], []] },
    {
      group: 'General',
      label: 'Colour',
      kind: 'CHOICE',
      unit: null,
      values: [['Black', 'Green, matte'], ['Black']],
    },
  ],
}

function shopWith(comparison: Comparison) {
  const api = standInApi()
  api.answers('get', '/api/v1/compare', comparison)
  return api
}

const open = async (product?: string | string[]) =>
  render(
    await ComparePage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(product === undefined ? {} : { product }),
    }),
  )

const BOTH = [PHONE.slug, NORD.slug]
const title = () => screen.getByRole('heading', { level: 1 }).textContent
const links = () =>
  Object.fromEntries(
    screen
      .getAllByRole('link')
      .map((link) => [
        link.getAttribute('aria-label') ?? link.textContent,
        link.getAttribute('href'),
      ]),
  )
/** The lines of one cell stand below each other. */
const textOf = (cell: Element) =>
  [...(cell.querySelector('.block') ? cell.querySelectorAll('.block') : [cell])]
    .map(({ textContent }) => textContent)
    .join(' | ')
const rows = () =>
  Object.fromEntries(
    screen
      .getAllByRole('row')
      .filter((row) => row.querySelector('th[scope=row]'))
      .map((row) => [
        row.querySelector('th')!.textContent,
        [...row.querySelectorAll('td')].map(textOf),
      ]),
  )

describe('products side by side', () => {
  it('stand in the order of the address, with one question to the API', async () => {
    const api = shopWith(TWO)

    await open(BOTH)

    expect(api.calls).toEqual([
      'GET /api/v1/compare?product=samsung-galaxy-a56&product=oneplus-nord-5',
    ])
    expect(title()).toBe('Compare products')
    const names = screen.getAllByRole('columnheader').map((name) => name.textContent)
    expect(names).toEqual(['Samsung Galaxy A56', 'OnePlus Nord 5'])
    expect(links()).toEqual({
      'Galaxy A56': '/p/samsung-galaxy-a56',
      'Nord 5': '/p/oneplus-nord-5',
      'Remove Galaxy A56': '/compare?product=oneplus-nord-5',
      'Remove Nord 5': '/compare?product=samsung-galaxy-a56',
      'Add another one from Phones': '/c/phones',
    })
  })

  it('say in words where they differ, and what nobody knows', async () => {
    shopWith(TWO)

    await open(BOTH)

    expect(rows()).toEqual({
      'Price Different': ['From ₹29,999MRP ₹34,99914% off', '₹31,999.50MRP ₹34,99914% off'],
      'Country of origin Different': ['India', 'China'],
      'Size Different': ['6.7 inches', '6.1 inches'],
      Panel: ['AMOLED', 'Not specified'],
      '5G': ['Yes', 'Yes'],
      'Colour Different': ['Black | Green, matte', 'Black'],
    })
    const groups = document.querySelectorAll('th[scope=rowgroup]')
    expect([...groups].map((group) => group.textContent)).toEqual(['Display', 'General'])
  })

  it('differ in nothing when they are the same', async () => {
    shopWith({ products: [PHONE, { ...PHONE, slug: 'b' }], specifications: [] })

    await open(['samsung-galaxy-a56', 'b'])

    expect(Object.keys(rows())).toEqual(['Price', 'Country of origin'])
    expect(screen.getByText(/^We have no specifications to compare/)).toBeDefined()
  })

  it('show what an admin typed, and never run it', async () => {
    const script = '<script>alert(1)</script><img src=x onerror=alert(1)>'
    shopWith({
      products: [{ ...PHONE, name: script, brand: script }, NORD],
      specifications: [
        { group: script, label: script, kind: 'TEXT', unit: null, values: [[script], []] },
      ],
    })

    await open(BOTH)

    expect(document.querySelectorAll('script, img[src=x]')).toHaveLength(0)
    expect(rows()[script]).toEqual([script, 'Not specified'])
  })

  it('are what is ticked on all other pages', async () => {
    shopWith(TWO)

    await open([...BOTH, 'gone'])

    expect(JSON.parse(sessionStorage.getItem('compare')!)).toMatchObject({
      category: { slug: 'phones', name: 'Phones' },
      products: BOTH,
    })
  })
})

describe('an address that asks for something else', () => {
  it.each([
    [['gone'], 'One product of this address is not on sale any more, so it is left out.'],
    [
      ['gone', 'Not-Possible'],
      '2 products of this address are not on sale any more, so they are left out.',
    ],
  ])('leaves out what is gone, and says so (%j)', async (gone, sentence) => {
    const api = shopWith(TWO)

    await open([...BOTH, ...gone])

    expect(screen.getByText(sentence)).toBeDefined()
    expect(screen.getAllByRole('columnheader')).toHaveLength(2)
    // No product can have the second one, so the API is not asked about it.
    expect(api.calls.join()).toMatch(/&product=gone$/)
  })

  it('shows the first four of five, and says so', async () => {
    const four = [PHONE, NORD, CMF, { ...CMF, slug: 'd' }]
    const api = shopWith({ products: four, specifications: [] })

    await open([...four.map(({ slug }) => slug), 'a-fifth-one'])

    expect(api.calls.join()).not.toContain('fifth')
    expect(screen.getByText(/^No more than 4 products fit/)).toBeDefined()
    expect(screen.queryByText(/left out/)).toBeNull()
    expect(links()).not.toHaveProperty('Add another one from Phones')
  })

  it('says nothing about a fifth one when there are four', async () => {
    const four = [PHONE, NORD, CMF, { ...CMF, slug: 'd' }]
    shopWith({ products: four, specifications: [] })

    await open(four.map(({ slug }) => slug))

    expect(screen.queryByText(/No more than/)).toBeNull()
    expect(screen.queryByText(/left out/)).toBeNull()
  })

  it.each([undefined, '', []])('says what to do when it names nothing (%j)', async (product) => {
    const api = standInApi()

    await open(product)

    expect(title()).toBe('Nothing to compare yet')
    expect(links()).toEqual({ 'Look around the shop': '/' })
    expect(api.calls).toEqual([])
  })

  it('leaves what was ticked before when it names nothing', async () => {
    sessionStorage.setItem('compare', '{"category":{"slug":"phones"},"products":["a"]}')
    act(readAgain)

    await open()

    expect(sessionStorage.getItem('compare')).toContain('"a"')
  })

  it('leads from one product to others of its category', async () => {
    shopWith({ products: [PHONE], specifications: [] })

    await open(PHONE.slug)

    expect(title()).toBe('One more is needed')
    expect(screen.getByText(/next to Galaxy A56/).textContent).not.toContain('left out')
    expect(links()).toEqual({ 'Show Phones': '/c/phones' })
  })

  it('says why only one of two is left', async () => {
    shopWith({ products: [PHONE], specifications: [] })

    await open([PHONE.slug, 'gone'])

    expect(title()).toBe('One more is needed')
    expect(screen.getByText(/^One product of this address is not on sale any more/)).toBeDefined()
  })

  it.each([
    ['gone', 1],
    ['Not-Possible', 0],
  ])('says so when nothing of it is on sale (%s)', async (product, calls) => {
    const api = shopWith({ products: [], specifications: [] })

    await open(product)

    expect(title()).toBe('Not on sale any more')
    expect(api.calls).toHaveLength(calls)
    expect(JSON.parse(sessionStorage.getItem('compare')!)).toMatchObject({ products: [] })
  })

  it('says why products of two categories do not go together', async () => {
    standInApi().refuses('get', '/api/v1/compare', 'products_not_comparable', 409)

    await open(BOTH)

    expect(title()).toBe('These products cannot be compared')
    expect(screen.getByText(/^Only products of one category/)).toBeDefined()
  })

  it('says that the API does not answer, and never that nothing is there', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined)
    standInApi().refuses('get', '/api/v1/compare', 'internal_error', 500)

    await open(BOTH)

    const alert = within(screen.getByRole('alert'))
    expect(alert.getByRole('heading', { level: 1 }).textContent).toBe('That did not work')
  })
})
