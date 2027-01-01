// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import LoadingProducts from './loading'
import ProductsPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/products',
  useRouter: () => ({}),
}))

afterEach(cleanup)

it('names the filters that leave nothing, and takes away one at a time', async () => {
  const api = standInApi()
  const nothing = { items: [], page: 1, size: 50, totalItems: 0, totalPages: 0 }
  api.answers('get', '/api/v1/admin/catalog/products', nothing)
  api.answers('get', '/api/v1/admin/catalog/categories', { items: [] })
  api.answers('get', '/api/v1/admin/catalog/brands', {
    items: [{ id: '7', version: 0, slug: 'boat', name: 'boAt' }],
  })

  render(
    await ProductsPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve({ text: 'a56', status: 'DRAFT', brand: '7' }),
    }),
  )

  const links = Object.fromEntries(
    screen
      .getAllByRole('link', { name: /^Take away/ })
      .map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
  expect(links).toEqual({
    'Take away a56': '/admin/products?brand=7&status=DRAFT',
    'Take away Draft': '/admin/products?brand=7&text=a56',
    'Take away boAt': '/admin/products?status=DRAFT&text=a56',
  })
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/admin/products',
  )
})

type Line = components['schemas']['ProductAdminItem']

const A56: Line = {
  id: 'p1',
  name: 'Galaxy A56',
  status: 'PUBLISHED',
  brand: 'Samsung',
  category: 'Phones',
  versions: 2,
  lowestPricePaise: 2_999_900,
  picture: {
    files: [{ address: 'https://media.shop.test/a56-480.webp', width: 480, height: 480 }],
  },
}
const BUDS: Line = {
  id: 'p2',
  name: 'Galaxy Buds',
  status: 'DRAFT',
  brand: 'Samsung',
  category: 'Earphones',
  versions: 0,
  lowestPricePaise: null,
  picture: null,
}

async function listOf(items: Line[], address: Record<string, string> = {}) {
  const api = standInApi()
  api.answers('get', '/api/v1/admin/catalog/products', {
    items,
    page: 1,
    size: 50,
    totalItems: items.length,
    totalPages: 1,
  })
  api.answers('get', '/api/v1/admin/catalog/categories', { items: [] })
  api.answers('get', '/api/v1/admin/catalog/brands', { items: [] })
  render(
    await ProductsPage({ params: Promise.resolve({}), searchParams: Promise.resolve(address) }),
  )
}

it('lists each product with its first picture, its versions, its lowest price and its state', async () => {
  await listOf([A56, BUDS])

  expect(screen.getByText('2 products')).toBeTruthy()
  const table = within(screen.getByRole('table', { name: 'Products, the newest first' }))
  expect(
    table
      .getAllByRole('row')
      .slice(1)
      .map((row) => row.textContent),
  ).toEqual([
    'Galaxy A56SamsungPhones2from ₹29,999On sale',
    'Galaxy BudsSamsungEarphonesNone yetDraft',
  ])
  // The picture says nothing: the name beside it does.
  expect(table.getAllByRole('presentation')).toHaveLength(1)
  expect(table.getByRole('link', { name: 'Galaxy Buds' }).getAttribute('href')).toBe(
    '/admin/products/p2',
  )
  const cards = within(screen.getByRole('list', { name: 'Products, the newest first' }))
  expect(cards.getAllByRole('listitem').map((card) => card.textContent)).toEqual([
    'Galaxy A56On saleSamsung, Phones2 versions from ₹29,999',
    'Galaxy BudsDraftSamsung, EarphonesNo version yet',
  ])
  expect(cards.getAllByRole('presentation')).toHaveLength(1)
  // A thumb hits the whole card.
  const link = cards.getByRole('link', { name: 'Galaxy A56' })
  expect(link.className).toContain('before:absolute before:inset-0')
  expect(link.closest('li')!.className.split(' ')).toContain('relative')
  // The table on a laptop, the cards on a phone.
  expect(screen.getByRole('table').className.split(' ')).toEqual(
    expect.arrayContaining(['hidden', 'lg:table']),
  )
  expect(
    screen.getByRole('list', { name: 'Products, the newest first' }).className.split(' '),
  ).toContain('lg:hidden')
  expect(screen.getByRole('link', { name: 'Add a product' }).getAttribute('href')).toBe(
    '/admin/products/new',
  )
})

it('has a tab for each state, which keeps the search and starts at the first page', async () => {
  await listOf([BUDS], { text: 'galaxy', status: 'DRAFT', page: '2' })

  const tabs = within(screen.getByRole('navigation', { name: 'Products by state' }))
  expect(
    tabs
      .getAllByRole('link')
      .map((tab) => [tab.textContent, tab.getAttribute('href'), tab.getAttribute('aria-current')]),
  ).toEqual([
    ['All', '/admin/products?text=galaxy', null],
    ['On sale', '/admin/products?text=galaxy&status=PUBLISHED', null],
    ['Drafts', '/admin/products?text=galaxy&status=DRAFT', 'page'],
    ['Not sold any more', '/admin/products?text=galaxy&status=ARCHIVED', null],
  ])
  // A short word such as "All" is still as wide as a thumb.
  expect(tabs.getByRole('link', { name: 'All' }).className.split(' ')).toContain('min-w-11')
  // The search keeps the tab.
  const search = screen.getByRole('search')
  expect(search.querySelector<HTMLInputElement>('input[name="status"]')!.value).toBe('DRAFT')
})

it('shows boxes in the place of the list while it loads, under the same title', () => {
  render(<LoadingProducts />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Products')
  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the products')
})
