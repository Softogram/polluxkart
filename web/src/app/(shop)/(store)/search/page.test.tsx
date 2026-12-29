// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { listOf, PHONE, phones, type Card, type List } from '@/test/product-list'
import { NO_SUMMARIES, twelveFor } from '@/test/reviews'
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

const found = (items: Card[], more?: Partial<List>) => ({
  correctedTo: null,
  list: listOf(items, more),
})

/** A search that finds this, whose products have no published review. */
function shopThatFinds(answer: { correctedTo: string | null; list: List }) {
  const api = standInApi()
  api.answers('get', '/api/v1/search', answer)
  api.answers('get', '/api/v1/reviews/summaries', NO_SUMMARIES)
  return api
}

type Address = Record<string, string | string[]>

const at = (address: Address) => ({
  params: Promise.resolve({}),
  searchParams: Promise.resolve(address),
})

const open = async (address: Address) => render(await SearchPage(at(address)))

const title = () => screen.getByRole('heading', { level: 1 }).textContent

it('shows what was found, with every number from the API', async () => {
  const api = shopThatFinds(found([PHONE]))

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
  expect(api.calls).toEqual([
    'GET /api/v1/search?q=galaxy&page=1',
    `GET /api/v1/reviews/summaries?product=${PHONE.id}`,
  ])
})

// P1 and P2 of issue 396
it('shows the stars of what it found, and opens without them when nobody can say', async () => {
  const [plain, rated] = phones(2) as [Card, Card]
  const api = shopThatFinds(found([plain, rated]))
  api.answers('get', '/api/v1/reviews/summaries', twelveFor(rated))

  await open({ q: 'galaxy' })

  const [first, second] = screen.getAllByRole('article').map((each) => each.textContent)
  expect(first).not.toMatch(/out of 5|review/)
  expect(second).toContain('4.3 out of 5, from 12 reviews')
  cleanup()

  api.refuses('get', '/api/v1/reviews/summaries', 'internal_error', 500)
  await open({ q: 'galaxy' })

  expect(screen.getAllByRole('article')).toHaveLength(2)
  expect(screen.getByRole('main').textContent).not.toMatch(/out of 5|review/)
})

it.each([
  [1, ['Next page']],
  [2, ['Previous page', 'Next page']],
  [3, ['Previous page']],
])('leads from page %i only to pages that exist', async (page, expected) => {
  shopThatFinds(found([PHONE], { page, totalPages: 3 }))

  await open({ q: 'galaxy', page: String(page) })

  const pages = within(screen.getByRole('navigation', { name: 'Pages' }))
  expect(pages.getAllByRole('link').map(({ textContent }) => textContent)).toEqual(expected)
})

it('says nothing about a discount where there is none', async () => {
  const plain = { ...PHONE, severalPrices: false, mrpPaise: PHONE.pricePaise, discountPercent: 0 }
  shopThatFinds(found([plain]))

  await open({ q: 'galaxy' })

  expect(screen.getByText('₹29,999').textContent).toBe('₹29,999')
  expect(screen.queryByText(/MRP|off|From/)).toBeNull()
})

it('hands the filters of its address to the API, and shows them in its form', async () => {
  const api = shopThatFinds(found([PHONE], { page: 2, totalItems: 60, totalPages: 3 }))

  await open({
    q: 'phone',
    brand: 'samsung',
    category: 'phones',
    country: 'IN',
    minPrice: '10,000',
    maxPrice: '30000.50',
    sort: 'country',
    page: '2',
    // Products of different categories have none in common.
    spec: 'colour:Blue',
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
  const form = screen.getByRole<HTMLFormElement>('form', { name: 'Filter and sort', hidden: true })
  expect(Object.fromEntries(new FormData(form) as never)).toEqual({
    q: 'phone',
    brand: 'samsung',
    category: 'phones',
    country: 'IN',
    minPrice: '10,000',
    maxPrice: '30000.50',
    sort: 'country',
  })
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
  shopThatFinds({ ...found([PHONE]), correctedTo: 'samsung' })

  await open({ q: 'samsnug' })

  expect(title()).toBe('Results for “samsung”')
  expect(screen.getByText(/Nothing fits “samsnug”/)).toBeTruthy()
})

it.each([
  ['nothing was searched', {}, 'Search', 1],
  ['nothing was found', { q: 'toaster' }, 'Nothing found for “toaster”', 2],
])('leads to the categories when %s', async (_, address, heading, calls) => {
  const api = shopThatFinds(found([]))
  api.answers('get', '/api/v1/categories', {
    items: [
      { slug: 'phones', name: 'Phones', icon: null, picture: null, products: 2, inside: [] },
      {
        slug: 'cables',
        name: 'Cables & chargers',
        icon: null,
        picture: null,
        products: 1,
        inside: [],
      },
    ],
  })

  await open(address)

  expect(title()).toBe(heading)
  expect(screen.getByRole('link', { name: 'Cables & chargers' }).getAttribute('href')).toBe(
    '/c/cables',
  )
  expect(api.calls).toHaveLength(calls)
})

it('names the filters that leave nothing', async () => {
  shopThatFinds(found([]))

  await open({ q: 'galaxy a56', brand: 'nokia', page: '7' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Take away nokia' })).toBeTruthy()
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

it('asks the API for the products and for their stars, however many there are', async () => {
  for (const many of [1, 24]) {
    const api = shopThatFinds(found(phones(many)))

    await open({ q: 'galaxy' })

    expect(screen.getAllByRole('article')).toHaveLength(many)
    expect(api.calls).toHaveLength(2)
    cleanup()
  }
})

// An emoji counts as two letters. Half of one cannot stand in an address.
it('can cut a long text in the middle of an emoji', async () => {
  const api = shopThatFinds(found([PHONE]))

  await open({ q: 'a'.repeat(99) + '📱' })

  expect(api.calls[0]).toMatch(/^GET \/api\/v1\/search\?q=a{99}(&|%EF%BF%BD&)/)
  expect(screen.getAllByRole('article')).toHaveLength(1)
})

it('reads no more than the API does', async () => {
  const api = shopThatFinds(found([PHONE]))

  await open({ q: 'a'.repeat(500) })

  expect(api.calls[0]).toBe(`GET /api/v1/search?q=${'a'.repeat(100)}&page=1`)
})

it.each([
  [{}, 'Search'],
  [{ q: 'galaxy a56' }, 'Results for “galaxy a56”'],
])('has a title of its own (%o)', async (address, expected) => {
  expect((await generateMetadata(at(address))).title).toBe(expected)
})
