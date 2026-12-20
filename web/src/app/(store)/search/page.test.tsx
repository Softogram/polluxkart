// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import SearchPage, { generateMetadata } from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({}),
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(cleanup)

type Found = components['schemas']['ProductListSearch']
type Card = components['schemas']['ProductListCard']

const PHONE: Card = {
  slug: 'samsung-galaxy-a56',
  name: 'Galaxy A56',
  brand: 'Samsung',
  countryOfOrigin: 'IN',
  picture: {
    files: [{ address: 'https://media.polluxkart.com/a-320.jpg', width: 320, height: 240 }],
    alt: 'Galaxy A56 from the front',
  },
  pricePaise: 2999900,
  severalPrices: true,
  mrpPaise: 3499900,
  discountPercent: 14,
}

const found = (items: Card[], more: Partial<Found['list']> = {}): Found => ({
  correctedTo: null,
  list: {
    items,
    page: 1,
    size: 24,
    totalItems: items.length,
    totalPages: items.length === 0 ? 0 : 1,
    filters: {
      price: { lowestPaise: 2999900, highestPaise: 3299950 },
      brands: [{ slug: 'samsung', name: 'Samsung', products: 1 }],
      categories: [{ slug: 'phones', name: 'Phones', products: 1 }],
      countries: [{ value: 'IN', products: 1 }],
      specs: [],
    },
    ...more,
  },
})

type Address = Record<string, string | string[]>

const at = (address: Address) => ({
  params: Promise.resolve({}),
  searchParams: Promise.resolve(address),
})

const open = async (address: Address) => render(await SearchPage(at(address)))

const title = () => screen.getByRole('heading', { level: 1 }).textContent

it('shows what was found, with every number from the API', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/search', found([PHONE]))

  await open({ q: ' galaxy ' })

  expect(title()).toBe('Results for “galaxy”')
  const card = within(screen.getByRole('article'))
  expect(card.getByRole('heading', { name: 'Galaxy A56' })).toBeTruthy()
  expect(card.getByRole('img', { name: 'Galaxy A56 from the front' })).toBeTruthy()
  for (const text of ['Samsung', '₹34,999', '14% off', 'Origin: India'])
    expect(card.getByText(text)).toBeTruthy()
  expect(card.getByText('₹29,999').textContent).toBe('From ₹29,999')
  expect(screen.getByText('One product. Prices include all taxes.')).toBeTruthy()
  expect(screen.queryByRole('navigation', { name: 'Pages' })).toBeNull()
  expect(api.calls).toEqual(['GET /api/v1/search?q=galaxy&page=1'])
})

it('has a box with what was typed, for the next search', async () => {
  standInApi().answers('get', '/api/v1/search', found([PHONE]))

  await open({ q: 'galaxy', brand: 'samsung' })

  const box = screen.getByRole<HTMLInputElement>('searchbox', { name: /^Search for a product/ })
  expect(box.value).toBe('galaxy')
  // A browser stops there, and the API refuses more.
  expect(box.maxLength).toBe(100)
  const form = screen.getByRole<HTMLFormElement>('search')
  expect(form.getAttribute('action')).toBe('/search')
  expect([...new FormData(form).keys()]).toEqual(['q'])
})

it.each([
  [1, ['Next page']],
  [2, ['Previous page', 'Next page']],
  [3, ['Previous page']],
])('leads from page %i only to pages that exist', async (page, expected) => {
  standInApi().answers('get', '/api/v1/search', found([PHONE], { page, totalPages: 3 }))

  await open({ q: 'galaxy', page: String(page) })

  const pages = within(screen.getByRole('navigation', { name: 'Pages' }))
  expect(pages.getAllByRole('link').map(({ textContent }) => textContent)).toEqual(expected)
})

it('says nothing about a discount where there is none', async () => {
  const plain = { ...PHONE, severalPrices: false, mrpPaise: PHONE.pricePaise, discountPercent: 0 }
  standInApi().answers('get', '/api/v1/search', found([plain]))

  await open({ q: 'galaxy' })

  expect(screen.getByText('₹29,999').textContent).toBe('₹29,999')
  expect(screen.queryByText(/MRP|off|From/)).toBeNull()
})

it('hands the filters of its address to the API, and shows them in its fields', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/search', found([PHONE], { page: 2, totalItems: 60, totalPages: 3 }))

  await open({
    q: 'phone',
    brand: 'samsung',
    category: 'phones',
    country: 'IN',
    minPrice: '10,000',
    maxPrice: '30000.50',
    sort: 'country',
    page: '2',
    utm_source: 'whatsapp',
  })

  const [, query] = api.calls[0]!.split('?')
  expect(Object.fromEntries(new URLSearchParams(query))).toEqual({
    q: 'phone',
    brand: 'samsung',
    category: 'phones',
    country: 'IN',
    minPricePaise: '1000000',
    maxPricePaise: '3000050',
    sort: 'country',
    page: '2',
  })
  for (const [label, shown] of [
    ['Brand', 'Samsung (1)'],
    ['Category', 'Phones (1)'],
    ['Country of origin', 'India (1)'],
    ['Lowest price in rupees', '10,000'],
    ['Highest price in rupees', '30000.50'],
    ['Sort by', 'Country of origin, A to Z'],
  ] as const) {
    expect(screen.getByLabelText(label)).toHaveProperty('tagName')
    expect(screen.getByDisplayValue(shown)).toBe(screen.getByLabelText(label))
  }
  // What is chosen stays in sight, and the next choice belongs to the same search.
  const form = screen.getByRole<HTMLFormElement>('form', { name: 'Filter and sort' })
  expect(form.closest('details')?.open).toBe(true)
  expect(new FormData(form).get('q')).toBe('phone')
  expect(screen.getByText('60 products. Prices include all taxes.')).toBeTruthy()
  const pages = within(screen.getByRole('navigation', { name: 'Pages' }))
  expect(pages.getByText('Page 2 of 3')).toBeTruthy()
  const next = pages.getByRole('link', { name: 'Next page' }).getAttribute('href')!
  expect(Object.fromEntries(new URL(next, 'https://shop').searchParams)).toMatchObject({
    q: 'phone',
    brand: 'samsung',
    minPrice: '10,000',
    page: '3',
  })
})

it('says which word it searched for instead of the one that nobody knows', async () => {
  standInApi().answers('get', '/api/v1/search', { ...found([PHONE]), correctedTo: 'samsung' })

  await open({ q: 'samsnug' })

  expect(title()).toBe('Results for “samsung”')
  expect(screen.getByText(/Nothing fits “samsnug”/)).toBeTruthy()
})

it.each([
  ['nothing was searched', {}, 'Search', 1],
  ['nothing was found', { q: 'toaster' }, 'Nothing found for “toaster”', 2],
])('leads to the categories when %s', async (_, address, heading, calls) => {
  const api = standInApi()
  api.answers('get', '/api/v1/search', found([]))
  api.answers('get', '/api/v1/categories', {
    items: [
      { slug: 'phones', name: 'Phones', inside: [] },
      { slug: 'cables', name: 'Cables & chargers', inside: [] },
    ],
  })

  await open(address)

  expect(title()).toBe(heading)
  expect(screen.getByRole('link', { name: 'Cables & chargers' }).getAttribute('href')).toBe(
    '/search?q=Cables+%26+chargers',
  )
  expect(api.calls).toHaveLength(calls)
})

it('names the filters that leave nothing, also one that nobody offers', async () => {
  standInApi().answers('get', '/api/v1/search', found([]))

  await open({
    q: 'galaxy a56',
    brand: ['samsung', 'nokia'],
    country: ['IN', 'not a country'],
    maxPrice: '500',
    page: '7',
  })

  const named = screen.getAllByRole('listitem').map(({ textContent }) => textContent)
  expect(named).toEqual(['nokia', 'Samsung', 'India', 'not a country', 'Up to ₹500', 'Page 7'])
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/search?q=galaxy+a56',
  )
})

it('says that something went wrong, with the reference for our support', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', '/api/v1/search', 'internal_error', 500)

  await open({ q: 'galaxy' })

  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
})

it('is not found at an address that the API does not understand', async () => {
  standInApi().refuses('get', '/api/v1/search', 'validation_failed', 400)

  await expect(open({ q: 'galaxy', sort: 'popular' })).rejects.toThrow('is not found')
})

it('asks the API once, however many products there are', async () => {
  for (const many of [1, 24]) {
    const api = standInApi()
    const items = Array.from({ length: many }, (_, place) => ({ ...PHONE, slug: `phone-${place}` }))
    api.answers('get', '/api/v1/search', found(items))

    await open({ q: 'galaxy' })

    expect(screen.getAllByRole('article')).toHaveLength(many)
    expect(api.calls).toHaveLength(1)
    cleanup()
  }
})

// An emoji counts as two letters. Half of one cannot stand in an address.
it('can cut a long text in the middle of an emoji', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/search', found([PHONE]))

  await open({ q: 'a'.repeat(99) + '📱' })

  expect(api.calls).toHaveLength(1)
  expect(screen.getAllByRole('article')).toHaveLength(1)
})

it('reads no more than the API does', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/search', found([PHONE]))

  await open({ q: 'a'.repeat(500) })

  expect(api.calls).toEqual([`GET /api/v1/search?q=${'a'.repeat(100)}&page=1`])
})

it.each([
  [{}, 'Search'],
  [{ q: 'galaxy a56' }, 'Results for “galaxy a56”'],
])('has a title of its own (%o)', async (address, expected) => {
  expect((await generateMetadata(at(address))).title).toBe(expected)
})
