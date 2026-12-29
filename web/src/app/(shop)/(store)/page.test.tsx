// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ShopFrame } from '@/components/store/ShopFrame'
import { ApiError } from '@/lib/api/errors'
import { EMPTY_CART } from '@/lib/cart'
import { forgetCart } from '@/lib/known-cart'
import type { components } from '@/lib/api/schema'
import type { ShownCategory } from '@/lib/shown-categories'
import { standInApi } from '@/test/api'
import { watchSizes } from '@/test/observers'
import { NO_SUMMARIES, twelveFor } from '@/test/reviews'
import HomePage from './page'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/',
  useSearchParams: () => new URLSearchParams(),
}))

type Card = components['schemas']['ProductListCard']

// The band at the bottom of the frame measures itself.
beforeEach(() => void watchSizes())
afterEach(() => {
  cleanup()
  forgetCart()
  vi.unstubAllGlobals()
})

const SHELF: ShownCategory[] = [
  {
    slug: 'audio',
    name: 'Audio',
    icon: 'HEADPHONES',
    picture: null,
    products: 5,
    inside: [
      { slug: 'earbuds', name: 'Earbuds', products: 3 },
      { slug: 'headphones', name: 'Headphones', products: 2 },
    ],
  },
  {
    slug: 'cables-chargers',
    name: 'Cables & chargers',
    icon: null,
    picture: null,
    products: 1,
    inside: [],
  },
]

let cards = 0

const card = (name: string): Card => ({
  id: `0190a1b2-0000-7000-8000-${String(++cards).padStart(12, '0')}`,
  slug: name.toLowerCase().replaceAll(' ', '-'),
  name,
  brand: 'boAt',
  category: { slug: 'earbuds', name: 'Earbuds' },
  countryOfOrigin: 'IN',
  picture: {
    files: [{ address: 'https://media.example/a-320.jpg', width: 320, height: 240 }],
    alt: `${name} from the front`,
  },
  pricePaise: 129_900,
  severalPrices: false,
  mrpPaise: 199_900,
  discountPercent: 35,
})

function shopWith(categories: ShownCategory[], products: Card[]) {
  const api = standInApi()
  api.answers('get', '/api/v1/auth/session', { signedIn: false, name: null })
  api.answers('get', '/api/v1/categories', { items: categories })
  api.answers('get', '/api/v1/seller', { seller: null })
  api.answers('get', '/api/v1/cart', EMPTY_CART)
  api.answers('get', '/api/v1/reviews/summaries', NO_SUMMARIES)
  api.answers('get', '/api/v1/products', {
    items: products,
    page: 1,
    size: 12,
    totalItems: products.length,
    totalPages: 1,
    filters: { price: null, brands: [], categories: [], countries: [], specs: [] },
  })
  return api
}

const headings = () => screen.getAllByRole('heading').map((one) => one.textContent)

// F1 of issue 408
it('leads to every category from a tile named by it, and to the categories inside', async () => {
  shopWith(SHELF, [card('Airdopes 141')])
  render(await HomePage())

  const tiles = within(screen.getByRole('region', { name: 'Shop by category' }))
  const named = (links: HTMLElement[]) =>
    links.map((link) => [link.textContent, link.getAttribute('href')])
  expect(tiles.getAllByRole('heading', { level: 3 }).map((name) => name.textContent)).toEqual([
    'Audio',
    'Cables & chargers',
  ])
  expect(
    named(
      tiles.getAllByRole('heading', { level: 3 }).map((name) => within(name).getByRole('link')),
    ),
  ).toEqual([
    ['Audio', '/c/audio'],
    ['Cables & chargers', '/c/cables-chargers'],
  ])
  expect(
    named(within(tiles.getByRole('list', { name: 'Inside Audio' })).getAllByRole('link')),
  ).toEqual([
    ['Earbuds', '/c/earbuds'],
    ['Headphones', '/c/headphones'],
  ])
  expect(tiles.queryByRole('list', { name: 'Inside Cables & chargers' })).toBeNull()
  // The number of products comes with #437, and nothing stands in its place until then.
  expect(tiles.queryByText(/product/)).toBeNull()
})

// F2 of issue 408
it('leads down to what is new, from the top of the page', async () => {
  shopWith(SHELF, [card('Airdopes 141')])
  render(await HomePage())

  expect(screen.getByRole('link', { name: 'See what is new' }).getAttribute('href')).toBe('#newest')
  expect(document.getElementById('newest')?.textContent).toBe('New in the shop')
})

it('shows the newest products in the order of the API, and waits with all pictures but the first', async () => {
  const api = shopWith(SHELF, ['Nord 5', 'Airdopes 141', 'Galaxy A56'].map(card))
  render(await HomePage())

  expect(api.calls).toContain('GET /api/v1/products?size=12')
  const products = within(screen.getByRole('region', { name: 'New in the shop' }))
  expect(products.getAllByRole('heading', { level: 3 }).map((name) => name.textContent)).toEqual([
    'Nord 5',
    'Airdopes 141',
    'Galaxy A56',
  ])
  expect(products.getAllByRole('article')[0]!.textContent).toContain('₹1,299')
  expect(products.getAllByRole('img').map((picture) => picture.getAttribute('loading'))).toEqual([
    'eager',
    'lazy',
    'lazy',
  ])
})

// P1 of issue 396
it('shows the stars of the products that have published reviews, from one question', async () => {
  const [nord, airdopes] = ['Nord 5', 'Airdopes 141'].map(card) as [Card, Card]
  const api = shopWith(SHELF, [nord, airdopes])
  api.answers('get', '/api/v1/reviews/summaries', twelveFor(airdopes))
  render(await HomePage())

  const [first, second] = screen.getAllByRole('article').map((each) => each.textContent)
  expect(first).not.toMatch(/out of 5|review/)
  expect(second).toContain('4.3 out of 5, from 12 reviews')
  expect(api.calls.filter((call) => call.includes('reviews'))).toEqual([
    `GET /api/v1/reviews/summaries?product=${nord.id}&product=${airdopes.id}`,
  ])
})

// P2 of issue 396
it('shows its products without stars when nobody can say what reviews they have', async () => {
  shopWith(SHELF, [card('Nord 5')]).refuses(
    'get',
    '/api/v1/reviews/summaries',
    'internal_error',
    500,
  )
  render(await HomePage())

  expect(screen.getByRole('article').textContent).toContain('₹1,299')
  expect(screen.getByRole('article').textContent).not.toMatch(/out of 5|review/)
})

it('says so when nothing is on sale yet, and makes nothing up', async () => {
  shopWith([], [])
  render(await HomePage())

  expect(headings()).toEqual([
    'Electronics online in India',
    'Our first products are coming',
    'What you can count on',
    'A GST invoice with every order',
    'Prices with all taxes',
    'The country of origin on every product',
  ])
  expect(screen.queryByRole('article')).toBeNull()
  expect(document.body.textContent).not.toContain('₹')
  // F3 of issue 408: nothing leads to what is not there.
  expect(screen.queryByRole('link', { name: 'See what is new' })).toBeNull()
  expect(screen.queryByRole('region', { name: 'Shop by category' })).toBeNull()
})

it('asks the API as often for 20 categories and 12 products as for 2 and 1', async () => {
  const callsFor = async (categories: number, products: number) => {
    const api = shopWith(
      Array.from({ length: categories }, (_, number) => ({
        slug: `category-${number}`,
        name: `Category ${number}`,
        icon: null,
        picture: null,
        products: 1,
        inside: [],
      })),
      Array.from({ length: products }, (_, number) => card(`Product ${number}`)),
    )
    render(await ShopFrame({ children: await HomePage() }))
    // The header asks these two from the browser.
    await vi.waitFor(() => expect(api.calls).toContain('GET /api/v1/auth/session'))
    await vi.waitFor(() => expect(api.calls).toContain('GET /api/v1/cart'))
    cleanup()
    return api.calls.length
  }

  expect(await callsFor(20, 12)).toBe(await callsFor(2, 1))
})

// The website keeps the last good page for this case. tests/addresses.test.ts looks at that.
it.each(['/api/v1/categories', '/api/v1/products'] as const)(
  'shows no products when %s has a problem',
  async (path) => {
    shopWith(SHELF, [card('Airdopes 141')]).refuses('get', path, 'service_unavailable', 503)

    await expect(HomePage()).rejects.toThrow(ApiError)
  },
)
