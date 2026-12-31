// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { Category } from '@/lib/category'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import CategoryPage from './[id]/page'
import CategoriesPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/categories',
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}))

afterEach(cleanup)

const top = (id: string, name: string, slug: string): Category => ({
  id,
  version: 0,
  slug,
  name,
  parent: null,
  hsnCode: '85171300',
  gstRateBps: 1800,
})
const PHONES = top('1', 'Phones', 'phones')
const AUDIO = top('2', 'Audio', 'audio')
const CABLES = { ...top('3', 'Cables', 'cables'), hsnCode: null, gstRateBps: null }
const EARPHONES = { ...top('4', 'Earphones', 'earphones'), parent: '2' }
const SPEAKERS = { ...top('5', 'Speakers', 'speakers'), parent: '2' }
const FILE = { address: 'https://media.shop.test/phones-480.webp', width: 480, height: 480 }

/** What the shop shows: only categories with something on sale, and each one's face. */
const SHOWN = [
  {
    slug: 'audio',
    name: 'Audio',
    products: 7,
    icon: 'HEADPHONES' as const,
    picture: null,
    inside: [{ slug: 'earphones', name: 'Earphones', products: 7 }],
  },
  {
    slug: 'phones',
    name: 'Phones',
    products: 18,
    icon: 'PHONE' as const,
    picture: { files: [FILE] },
    inside: [],
  },
]

function shop(categories: Category[]) {
  const api = standInApi()
  api.answers('get', '/api/v1/admin/catalog/categories', { items: categories })
  api.answers('get', '/api/v1/categories', { items: SHOWN })
  return api
}

const rows = () =>
  within(screen.getByRole('table'))
    .getAllByRole('row')
    .slice(1)
    .map((row) => row.textContent)

it('lists each category with what the shop shows of it, those inside below their own', async () => {
  shop([AUDIO, CABLES, PHONES, EARPHONES, SPEAKERS])

  render(await CategoriesPage())

  expect(rows()).toEqual([
    'Audio78517130018%An icon, no picture yet',
    'Earphones, inside Audio78517130018%As Audio',
    'Speakers, inside Audio08517130018%As Audio',
    'Cables0NoneNoneNot shown, nothing is on sale',
    'Phones188517130018%A picture',
  ])
  expect(
    within(screen.getByRole('table'))
      .getByRole('link', { name: 'Speakers, inside Audio' })
      .getAttribute('href'),
  ).toBe('/admin/categories/5')
  // One inside stands set in, under its own.
  expect(
    within(screen.getByRole('table'))
      .getByRole('link', { name: 'Earphones, inside Audio' })
      .closest('div')!
      .className.split(' '),
  ).toContain('pl-14')
  const cards = within(screen.getByRole('list', { name: 'Categories' }))
  expect(cards.getByRole('list', { name: 'Inside Audio' }).textContent).toBe(
    'Earphones7 on saleSpeakers0 on sale',
  )
  expect(cards.getByText('7 on sale · HSN 85171300 · GST 18%')).toBeTruthy()
  expect(cards.getByText('0 on sale · HSN None · GST None')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Add a category' }).getAttribute('href')).toBe(
    '/admin/categories/new',
  )
})

it('still lists the categories when the shop cannot say what it shows', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  shop([PHONES]).refuses('get', '/api/v1/categories', 'service_unavailable', 503)

  render(await CategoriesPage())

  expect(rows()).toEqual(['PhonesNot known8517130018%Not known'])
  expect(screen.getByText(/could not be read just now/)).toBeTruthy()
})

it('leads to the first category', async () => {
  shop([])

  render(await CategoriesPage())

  expect(screen.getByRole('heading', { name: 'No category yet' })).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})

function shopOf(category: Category, categories: Category[]) {
  const api = shop(categories)
  api.answers('get', '/api/v1/admin/catalog/categories/{id}', {
    category,
    fields: [],
    look: { icon: 'PHONE', picture: null },
  })
  return api
}

it('says of one category how much it sells and where it stands, and puts its specifications first', async () => {
  shopOf(PHONES, [AUDIO, PHONES, EARPHONES])

  render(
    await CategoryPage({ params: Promise.resolve({ id: '1' }), searchParams: Promise.resolve({}) }),
  )

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Phones')
  expect(screen.getByText('18 products on sale. At the top, with nothing inside.')).toBeTruthy()
  expect(screen.getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual([
    'Specifications',
    'No specification yet',
    'On the front page',
    'Name and tax',
    'If it must go',
  ])
  expect(screen.getByText('None, a parcel')).toBeTruthy()
})

it('says where one inside another stands, and gives it no face of its own', async () => {
  shopOf(SPEAKERS, [AUDIO, PHONES, EARPHONES, SPEAKERS])

  render(
    await CategoryPage({ params: Promise.resolve({ id: '5' }), searchParams: Promise.resolve({}) }),
  )

  expect(screen.getByText('0 products on sale. Inside Audio.')).toBeTruthy()
  expect(
    screen.getByText(
      'Only a category at the top has a picture and an icon. This one stands in the tile of Audio.',
    ),
  ).toBeTruthy()
  expect(screen.queryByText('None, a parcel')).toBeNull()
})

it('counts the categories inside one at the top', async () => {
  shopOf(AUDIO, [AUDIO, PHONES, EARPHONES, SPEAKERS])

  render(
    await CategoryPage({ params: Promise.resolve({ id: '2' }), searchParams: Promise.resolve({}) }),
  )

  expect(screen.getByText('7 products on sale. At the top, with 2 categories inside.')).toBeTruthy()
})

it('says one product and one category inside in their own words', async () => {
  const api = shopOf(AUDIO, [AUDIO, PHONES, EARPHONES])
  api.answers('get', '/api/v1/categories', { items: [{ ...SHOWN[0]!, products: 1 }] })

  render(
    await CategoryPage({ params: Promise.resolve({ id: '2' }), searchParams: Promise.resolve({}) }),
  )

  expect(screen.getByText('1 product on sale. At the top, with one category inside.')).toBeTruthy()
})
