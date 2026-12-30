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
  api.answers('get', '/api/v1/news-bar', { sentence: null })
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
})

/** A picture in its three sizes, the smallest first, as the API names them. */
const pictureOf = (name: string) => ({
  files: [320, 640, 1280].map((width) => ({
    address: `https://media.example/${name}-${width}.jpg`,
    width,
    height: (width * 3) / 4,
  })),
})

const category = (name: string, look: Partial<ShownCategory> = {}): ShownCategory => ({
  slug: name.toLowerCase().replaceAll(' ', '-'),
  name,
  icon: null,
  picture: null,
  products: 1,
  inside: [],
  ...look,
})

const tileOf = (name: string) =>
  within(screen.getByRole('region', { name: 'Shop by category' }))
    .getByRole('heading', { name })
    .closest('li')!

// T1 of issue 437
it("shows each tile's picture whole, its icon until it has one, or the parcel, and its real number in words", async () => {
  shopWith(
    [
      category('Phones', { icon: 'PHONE', picture: pictureOf('phones'), products: 120_000 }),
      category('Audio', { icon: 'HEADPHONES', products: 14 }),
      category('Cables & chargers'),
    ],
    [card('Airdopes 141')],
  )
  render(await HomePage())

  const phones = tileOf('Phones')
  // The picture wins over the icon, and the name beside it says what it shows.
  const picture = phones.querySelector('img')!
  expect(picture.getAttribute('alt')).toBe('')
  expect(picture.getAttribute('srcset')).toBe(
    'https://media.example/phones-320.jpg 320w, https://media.example/phones-640.jpg 640w, https://media.example/phones-1280.jpg 1280w',
  )
  expect(picture.getAttribute('sizes')).toBe(
    '(min-width: 1280px) 376px, (min-width: 640px) 33vw, 50vw',
  )
  expect(phones.querySelector('svg')).toBeNull()
  expect(drawingIn(tileOf('Audio'))).toBe('lucide-headphones')
  // The tiles draw each icon once, and each tile points at its drawing.
  expect(tileOf('Audio').querySelector('use')!.getAttribute('href')).toBe('#face-tile-headphones')
  expect(tileOf('Audio').querySelector('img')).toBeNull()
  expect(drawingIn(tileOf('Cables & chargers'))).toBe('lucide-package')

  expect(['Phones', 'Audio', 'Cables & chargers'].map((name) => countIn(tileOf(name)))).toEqual([
    '1,20,000 products',
    '14 products',
    '1 product',
  ])
  // The face reaches to the tile's edges, and the name and the number keep room at its sides and below.
  const room = (element: Element) =>
    ['px-3', 'sm:px-5', 'pb-3', 'sm:pb-4'].filter((one) => element.classList.contains(one))
  expect([phones, phones.querySelector('h3')!, phones.querySelector('p')!].map(room)).toEqual([
    ['pb-3', 'sm:pb-4'],
    ['px-3', 'sm:px-5'],
    ['px-3', 'sm:px-5'],
  ])
})

/** Which of Lucide's drawings a tile points at: its class names it. */
function drawingIn(tile: Element) {
  const pointer = tile.querySelector('svg > use')!.getAttribute('href')!
  const tiles = screen.getByRole('region', { name: 'Shop by category' })
  const drawing = tiles.querySelector(`symbol${pointer} > svg`)!
  return [...drawing.classList].find((name) => name !== 'lucide' && name.startsWith('lucide-'))
}

const countIn = (tile: Element) =>
  [...tile.querySelectorAll('p')]
    .map((line) => line.textContent)
    .find((text) => /product/.test(text))

// T2 of issue 437
it('loads the pictures of the first row at once, the first before anything else, and the others when they come into sight', async () => {
  shopWith(
    ['One', 'Two', 'Three', 'Four', 'Five'].map((name) =>
      category(name, { picture: pictureOf(name.toLowerCase()) }),
    ),
    [card('Airdopes 141'), card('Nord 5')],
  )
  render(await HomePage())

  const tiles = screen.getByRole('region', { name: 'Shop by category' }).querySelectorAll('img')
  expect(
    [...tiles].map((one) => [one.getAttribute('loading'), one.getAttribute('fetchpriority')]),
  ).toEqual([
    ['eager', 'high'],
    ['eager', 'auto'],
    ['eager', 'auto'],
    ['lazy', 'auto'],
    ['lazy', 'auto'],
  ])
  // The new products stand below the tiles, so none of them is the first thing to see any more.
  const products = within(screen.getByRole('region', { name: 'New in the shop' }))
  expect(products.getAllByRole('img').map((one) => one.getAttribute('loading'))).toEqual([
    'lazy',
    'lazy',
  ])
})

// F2 of issue 408
it('leads down to what is new, from the top of the page', async () => {
  shopWith(SHELF, [card('Airdopes 141')])
  render(await HomePage())

  expect(screen.getByRole('link', { name: 'See what is new' }).getAttribute('href')).toBe('#newest')
  expect(document.getElementById('newest')?.textContent).toBe('New in the shop')
})

it('shows the newest products in the order of the API', async () => {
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

// T3 of issue 437: the pictures, icons and numbers come in the one answer that the page reads anyway.
it('asks the API as often for 20 categories and 12 products as for 2 and 1', async () => {
  const callsFor = async (categories: number, products: number) => {
    const api = shopWith(
      Array.from({ length: categories }, (_, number) =>
        category(`Category ${number}`, {
          icon: number % 2 ? 'LAPTOP' : null,
          picture: number % 3 ? pictureOf(`category-${number}`) : null,
          products: number + 1,
          inside: [{ slug: `inside-${number}`, name: `Inside ${number}`, products: 1 }],
        }),
      ),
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
