// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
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
