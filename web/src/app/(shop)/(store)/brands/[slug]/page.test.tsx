// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { listOf, PHONE, phones, type List } from '@/test/product-list'
import { NO_SUMMARIES } from '@/test/reviews'
import BrandPage, { generateMetadata } from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({}),
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(cleanup)

const PRODUCTS = '/api/v1/brands/{slug}/products'
const SAMSUNG = { slug: 'samsung', name: 'Samsung' }
const BOAT = { slug: 'boat', name: 'boAt' }

function shopWith(list: List, brands = [BOAT, SAMSUNG]) {
  const api = standInApi()
  api.answers('get', '/api/v1/brands', { items: brands })
  api.answers('get', PRODUCTS, list)
  api.answers('get', '/api/v1/reviews/summaries', NO_SUMMARIES)
  return api
}

type Address = Record<string, string | string[]>

const at = (slug: string, address: Address = {}) => ({
  params: Promise.resolve({ slug }),
  searchParams: Promise.resolve(address),
})

const open = async (slug: string, address?: Address) => render(await BrandPage(at(slug, address)))

// What all pages with a list have in common is tested with the page of a category.

it('shows the products of the brand, with a filter by category and by country, and none by brand', async () => {
  const api = shopWith(listOf([PHONE], { totalItems: 60, totalPages: 3 }))

  await open('samsung')

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Samsung')
  expect(screen.getByRole('article').textContent).toContain('₹29,999')
  expect(screen.getByRole('link', { name: 'Next page' }).getAttribute('href')).toBe(
    '/brands/samsung?page=2',
  )
  const groups = [...document.querySelectorAll('fieldset')].map((group) => [
    group.getAttribute('aria-label'),
    group.closest('details')!.open,
  ])
  expect(groups).toEqual([
    ['Category', true],
    ['Country of origin', false],
  ])
  expect(document.querySelector('form')!.getAttribute('action')).toBe('/brands/samsung')
  expect(api.calls).toEqual([
    'GET /api/v1/brands',
    'GET /api/v1/brands/samsung/products?page=1',
    `GET /api/v1/reviews/summaries?product=${PHONE.id}`,
  ])
})

it('hands the filters of its address to the API, and nothing else that stands there', async () => {
  const api = shopWith(listOf([PHONE], { page: 2, totalPages: 3 }))

  await open('samsung', {
    category: ['phones', 'audio'],
    country: 'IN',
    maxPrice: '30000.50',
    sort: 'country',
    page: '2',
    brand: 'boat',
    spec: 'colour:Blue',
    utm_source: 'whatsapp',
  })

  const [, query] = api.calls.find((call) => call.includes('/products?'))!.split('?')
  const sent = [...new URLSearchParams(query)].map(([name, value]) => `${name}=${value}`)
  expect(sent.sort()).toEqual([
    'category=audio',
    'category=phones',
    'country=IN',
    'maxPricePaise=3000050',
    'page=2',
    'sort=country',
  ])
  expect(screen.getByRole('link', { name: 'Take away Phones' }).getAttribute('href')).toBe(
    '/brands/samsung?category=audio&country=IN&maxPrice=30000.50&sort=country',
  )
})

it('asks the API as often for a large shop as for a small one', async () => {
  for (const many of [1, 24]) {
    const others = Array.from({ length: many }, (_, place) => ({
      slug: `brand-${place}`,
      name: `Brand ${place}`,
    }))
    const api = shopWith(listOf(phones(many)), [SAMSUNG, ...others])

    await open('samsung')

    expect(screen.getAllByRole('article')).toHaveLength(many)
    expect(api.calls).toHaveLength(3)
    cleanup()
  }
})

it('is not found when the brand has nothing on sale, without asking for its products', async () => {
  const api = shopWith(listOf([PHONE]))

  await expect(open('nokia')).rejects.toThrow('is not found')
  await expect(generateMetadata(at('nokia'))).rejects.toThrow('is not found')

  expect(new Set(api.calls)).toEqual(new Set(['GET /api/v1/brands']))
})

it('is not found when the brand went away a moment ago', async () => {
  shopWith(listOf([])).refuses('get', PRODUCTS, 'brand_not_found', 404)

  await expect(open('samsung')).rejects.toThrow('is not found')
})

it.each([
  [{}, 'Samsung', '/brands/samsung', undefined],
  [{ page: '2' }, 'Samsung, page 2', '/brands/samsung?page=2', undefined],
  [{ sort: 'newest' }, 'Samsung', '/brands/samsung', undefined],
  [{ category: 'phones' }, 'Samsung', '/brands/samsung', { index: false, follow: true }],
])('tells search engines what it is (%o)', async (address, title, canonical, robots) => {
  shopWith(listOf([PHONE]))

  const seen = await generateMetadata(at('samsung', address))

  expect(seen).toMatchObject({ title, alternates: { canonical } })
  expect(seen.robots).toEqual(robots)
})
