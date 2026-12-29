// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { listOf, PHONE, phones, type List } from '@/test/product-list'
import { NO_SUMMARIES, twelveFor } from '@/test/reviews'
import CategoryPage, { generateMetadata } from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({}),
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(cleanup)

const PRODUCTS = '/api/v1/categories/{slug}/products'

const AUDIO = {
  slug: 'audio',
  name: 'Audio',
  icon: null,
  picture: null,
  products: 5,
  inside: [
    { slug: 'earbuds', name: 'Earbuds', products: 3 },
    { slug: 'headphones', name: 'Headphones', products: 2 },
  ],
}
const PHONES = {
  slug: 'phones',
  name: 'Phones',
  icon: null,
  picture: null,
  products: 1,
  inside: [],
}

function shopWith(list: List, categories = [AUDIO, PHONES]) {
  const api = standInApi()
  api.answers('get', '/api/v1/categories', { items: categories })
  api.answers('get', PRODUCTS, list)
  api.answers('get', '/api/v1/reviews/summaries', NO_SUMMARIES)
  return api
}

type Address = Record<string, string | string[]>

const at = (slug: string, address: Address = {}) => ({
  params: Promise.resolve({ slug }),
  searchParams: Promise.resolve(address),
})

const open = async (slug: string, address?: Address) =>
  render(await CategoryPage(at(slug, address)))

it('shows the products of the category, with every number from the API', async () => {
  const api = shopWith(listOf([PHONE], { totalItems: 60, totalPages: 3 }))

  await open('phones')

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Phones')
  expect(screen.getByRole('article').textContent).toContain('₹29,999')
  expect(screen.getByText('60 products. Prices include all taxes.')).toBeTruthy()
  const pages = within(screen.getByRole('navigation', { name: 'Pages' }))
  expect(pages.getByRole('link', { name: 'Next page' }).getAttribute('href')).toBe(
    '/c/phones?page=2',
  )
  expect(screen.queryByRole('navigation', { name: /^Inside/ })).toBeNull()
  expect(api.calls).toEqual([
    'GET /api/v1/categories',
    'GET /api/v1/categories/phones/products?page=1',
    `GET /api/v1/reviews/summaries?product=${PHONE.id}`,
  ])
})

// P1 of issue 396
it.each<[string, Address]>([
  ['itself', {}],
  ['with a filter', { brand: 'samsung' }],
])('shows the stars of its products, from one question (the category %s)', async (_, address) => {
  const [plain, rated] = phones(2) as [typeof PHONE, typeof PHONE]
  const api = shopWith(listOf([plain, rated]))
  api.answers('get', '/api/v1/reviews/summaries', twelveFor(rated))

  await open('phones', address)

  const [first, second] = screen.getAllByRole('article').map((each) => each.textContent)
  expect(first).not.toMatch(/out of 5|review/)
  expect(second).toContain('4.3 out of 5, from 12 reviews')
  expect(api.calls.filter((call) => call.includes('reviews'))).toEqual([
    `GET /api/v1/reviews/summaries?product=${plain.id}&product=${rated.id}`,
  ])
})

// P2 of issue 396
it('opens without stars when nobody can say what reviews its products have', async () => {
  const api = shopWith(listOf([PHONE]))
  api.refuses('get', '/api/v1/reviews/summaries', 'internal_error', 500)

  await open('phones')

  expect(screen.getByRole('article').textContent).toContain('₹29,999')
  expect(screen.getByRole('article').textContent).not.toMatch(/out of 5|review/)
})

it('leads to the categories inside it', async () => {
  shopWith(listOf([PHONE]))

  await open('audio')

  const inside = within(screen.getByRole('navigation', { name: 'Inside Audio' }))
  const links = inside.getAllByRole('link').map((link) => link.getAttribute('href'))
  expect(links).toEqual(['/c/earbuds', '/c/headphones'])
})

it('shows a category inside another one too', async () => {
  shopWith(listOf([PHONE]))

  await open('earbuds')

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Earbuds')
})

it('hands the filters of its address to the API, and nothing else that stands there', async () => {
  const api = shopWith(listOf([PHONE], { page: 2, totalPages: 3 }))

  await open('phones', {
    brand: ['samsung', 'nothing'],
    country: ['IN', 'CN'],
    spec: ['storage:256 GB', 'five-g:true'],
    minPrice: '10,000',
    maxPrice: '30000.50',
    sort: 'price_asc',
    page: '2',
    category: 'audio',
    q: 'galaxy',
    utm_source: 'whatsapp',
  })

  const [, query] = api.calls.find((call) => call.includes('/products?'))!.split('?')
  expect([...new URLSearchParams(query)].map(([name, value]) => `${name}=${value}`).sort()).toEqual(
    [
      'brand=nothing',
      'brand=samsung',
      'country=CN',
      'country=IN',
      'maxPricePaise=3000050',
      'minPricePaise=1000000',
      'page=2',
      'sort=price_asc',
      'spec=five-g:true',
      'spec=storage:256 GB',
    ],
  )
})

it('names the filters that leave nothing', async () => {
  shopWith(listOf([]))

  await open('phones', { brand: 'nokia' })

  expect(screen.getByRole('link', { name: 'Take away nokia' }).getAttribute('href')).toBe(
    '/c/phones',
  )
})

it('asks the API as often for a large shop as for a small one', async () => {
  for (const many of [1, 24]) {
    const others = Array.from({ length: many }, (_, place) => ({
      ...AUDIO,
      slug: `audio-${place}`,
      name: `Audio ${place}`,
    }))
    const api = shopWith(listOf(phones(many)), [PHONES, ...others])

    await open('phones')

    expect(screen.getAllByRole('article')).toHaveLength(many)
    expect(api.calls).toHaveLength(3)
    cleanup()
  }
})

it('is not found when nobody can see the category, without asking for its products', async () => {
  const api = shopWith(listOf([PHONE]))

  await expect(open('toasters')).rejects.toThrow('is not found')
  await expect(generateMetadata(at('toasters'))).rejects.toThrow('is not found')

  expect(new Set(api.calls)).toEqual(new Set(['GET /api/v1/categories']))
})

it.each<Address>([{}, { brand: 'samsung' }])(
  'is not found when the category went away a moment ago (%o)',
  async (address) => {
    shopWith(listOf([])).refuses('get', PRODUCTS, 'category_not_found', 404)

    await expect(open('phones', address)).rejects.toThrow('is not found')
  },
)

it('is not found at an address that the API does not understand', async () => {
  shopWith(listOf([])).refuses('get', PRODUCTS, 'validation_failed', 400)

  await expect(open('phones', { sort: 'popular' })).rejects.toThrow('is not found')
})

it('says that something went wrong, and tells search engines by the status of the answer', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  shopWith(listOf([])).refuses('get', PRODUCTS, 'internal_error', 500)

  // Only Next.js can answer with a status, and only to an error that reaches it.
  await expect(open('phones')).rejects.toMatchObject({ code: 'internal_error' })

  await open('phones', { brand: 'samsung' })
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
})

const HIDDEN = { index: false, follow: true }

it.each([
  ['the category itself', {}, 'Phones', '/c/phones', undefined],
  ['what an advert added', { utm_source: 'x' }, 'Phones', '/c/phones', undefined],
  ['another page', { page: '2' }, 'Phones, page 2', '/c/phones?page=2', undefined],
  ['the first page', { page: '1' }, 'Phones', '/c/phones', undefined],
  ['the order that it has anyway', { sort: 'newest' }, 'Phones', '/c/phones', undefined],
  ['a filter', { country: 'IN' }, 'Phones', '/c/phones', HIDDEN],
  ['a page of a filter', { country: 'IN', page: '2' }, 'Phones', '/c/phones', HIDDEN],
  ['another order', { sort: 'price_asc' }, 'Phones', '/c/phones', HIDDEN],
])('tells search engines about %s', async (_, address, title, canonical, robots) => {
  const api = shopWith(listOf([PHONE]))

  const seen = await generateMetadata(at('phones', address))

  expect(seen).toMatchObject({ title, alternates: { canonical } })
  expect(seen.robots).toEqual(robots)
  // The page asks for these anyway.
  expect(api.calls).toEqual(['GET /api/v1/categories'])
})
