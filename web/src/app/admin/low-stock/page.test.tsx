// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import LoadingLowStock from './loading'
import LowStockPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/low-stock',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

type OnSale = components['schemas']['SkuAdminOnSale']

const ON_SALE = '/api/v1/admin/catalog/skus/on-sale'
const STOCK = '/api/v1/admin/inventory/stock'
const LIMIT = '/api/v1/admin/inventory/low-stock-limit'

interface Version {
  code: string
  name: string
  choices?: string
  onHand: number
  reserved?: number
  /** With the picture of its version. */
  pictured?: boolean
}

const FILE = { address: 'https://media.shop.test/buds-480.webp', width: 480, height: 480 }

/** The versions are on sale, in this order of catalog. */
function shopWith(versions: Version[], limit = 3) {
  const api = standInApi()
  const items: OnSale[] = versions.map(({ code, name, choices, pictured }) => ({
    sku: `sku-${code}`,
    code,
    product: 'product-1',
    productName: name,
    choices: choices ?? '',
    picture: pictured ? { files: [FILE] } : null,
  }))
  api.answers('get', LIMIT, { units: limit, version: 7 })
  api.answers('get', ON_SALE, { items, nextCursor: null })
  api.answers('get', STOCK, (asked) => ({
    items: asked.getAll('sku').map((sku) => {
      const { onHand, reserved = 0 } = versions.find(({ code }) => `sku-${code}` === sku)!
      return { sku, onHand, reserved, available: onHand - reserved }
    }),
  }))
  return api
}

async function show(address: Record<string, string> = {}) {
  render(
    await LowStockPage({ params: Promise.resolve({}), searchParams: Promise.resolve(address) }),
  )
}

const rows = () =>
  within(screen.getByRole('table'))
    .getAllByRole('row')
    .slice(1)
    .map((row) => row.textContent)

it('lists what is out of stock first, with words and not colour alone, and leads to receiving more', async () => {
  shopWith([
    { code: 'A56-BLU', name: 'Galaxy A56', choices: 'Blue', onHand: 3 },
    { code: 'A56-BLK', name: 'Galaxy A56', choices: 'Black', onHand: 4 },
    { code: 'BUDS', name: 'Galaxy Buds', onHand: 5, reserved: 5, pictured: true },
    { code: 'A17', name: 'Galaxy A17', onHand: 2, reserved: 1 },
  ])

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Low stock')
  expect(screen.getByText('One version is out of stock, and 2 more run low.')).toBeTruthy()
  expect(screen.getByText('3 or fewer').tagName).toBe('STRONG')
  expect(rows()).toEqual([
    'Galaxy BudsCode BUDS55Out of stock0Units arrived: Galaxy Buds',
    'Galaxy A17Code A1721Low1Units arrived: Galaxy A17',
    'Galaxy A56 (Blue)Code A56-BLU30Low3Units arrived: Galaxy A56 (Blue)',
  ])
  const table = within(screen.getByRole('table'))
  // The picture of its version, beside the name that says what it is.
  expect(table.getAllByRole('presentation')).toHaveLength(1)
  for (const name of ['Galaxy A56 (Blue)', 'Units arrived: Galaxy A56 (Blue)']) {
    expect(table.getByRole('link', { name }).getAttribute('href')).toBe(
      '/admin/products/product-1/versions/sku-A56-BLU/stock',
    )
  }
  // On a phone, the same in cards, with the numbers in words.
  const cards = within(screen.getByRole('list', { name: 'Versions that run low, fewest first' }))
  expect(cards.getAllByRole('listitem')[0]!.textContent).toBe(
    'Galaxy BudsCode BUDS · 5 in the shop, 5 held for ordersOut of stock0can be soldUnits arrived: Galaxy Buds',
  )
  expect(cards.getAllByRole('presentation')).toHaveLength(1)
  expect(screen.queryByText(/Only the first/)).toBeNull()
})

it('can go by name, and keeps that order in the address', async () => {
  shopWith([
    { code: 'B', name: 'Galaxy Buds', onHand: 0 },
    { code: 'A', name: 'Galaxy A17', onHand: 2 },
  ])

  await show({ sort: 'name' })

  expect(rows().map((row) => row?.slice(0, 11))).toEqual(['Galaxy A17C', 'Galaxy Buds'])
  const order = screen.getByRole('navigation', { name: 'Order' })
  expect(within(order).getByText('By name').getAttribute('aria-current')).toBe('page')
  expect(within(order).getByRole('link', { name: 'Fewest first' }).getAttribute('href')).toBe(
    '/admin/low-stock',
  )
})

it('shows 50 on a page, counts them all, and leads from page to page', async () => {
  shopWith(
    Array.from({ length: 120 }, (_, index) => ({
      code: `C${String(index).padStart(3, '0')}`,
      name: 'Galaxy A17',
      onHand: index % 4,
    })),
  )

  await show({ page: '3', sort: 'name' })

  expect(screen.getByText('30 versions are out of stock, and 90 more run low.')).toBeTruthy()
  expect(rows()).toHaveLength(20)
  expect(rows()[0]).toContain('Code C100')
  const pages = screen.getByRole('navigation', { name: 'Pages' })
  expect(pages.textContent).toContain('Page 3 of 3')
  expect(within(pages).getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/admin/low-stock?sort=name&page=2',
  )
})

it('shows the last page for a page that is too far, and the first for one that is no number', async () => {
  shopWith(Array.from({ length: 60 }, (_, index) => ({ code: `C${index}`, name: 'A', onHand: 0 })))

  await show({ page: '9' })
  expect(screen.getByRole('navigation', { name: 'Pages' }).textContent).toContain('Page 2 of 2')
  cleanup()

  shopWith(Array.from({ length: 60 }, (_, index) => ({ code: `C${index}`, name: 'A', onHand: 0 })))
  await show({ page: 'abc' })
  expect(screen.getByRole('navigation', { name: 'Pages' }).textContent).toContain('Page 1 of 2')
})

it('says plainly that nothing runs low', async () => {
  shopWith([{ code: 'A17', name: 'Galaxy A17', onHand: 4 }])

  await show()

  expect(screen.getByRole('heading', { name: 'Nothing runs low' })).toBeTruthy()
  expect(
    screen.getByText('Every version on sale can still be sold more than 3 times.'),
  ).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})

it('says that nothing is on sale yet, rather than that all is well', async () => {
  shopWith([])

  await show()

  expect(screen.getByRole('heading', { name: 'Nothing is on sale yet' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'To the products' }).getAttribute('href')).toBe(
    '/admin/products',
  )
})

it('says what the limit means, also when it is 0', async () => {
  shopWith([{ code: 'A17', name: 'Galaxy A17', onHand: 1 }], 0)

  await show()

  const rule = screen.getByRole('region', { name: 'When a version runs low' })
  expect(rule.textContent).toContain('A version stands here when none can still be sold')
  expect(within(rule).getByText('Change this number').tagName).toBe('SUMMARY')
  expect(screen.getByText('Every version on sale can still be sold.')).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('Runs low at').value).toBe('0')
  // On white inside the sage box: its hint is quiet grey, which is too faint on sage.
  expect(screen.getByLabelText('Runs low at').closest('div.bg-card')).not.toBeNull()
})

it('says when only a part of the shop was looked at', async () => {
  const api = standInApi()
  api.answers('get', LIMIT, { units: 3, version: 7 })
  api.answers('get', ON_SALE, (asked) => {
    const after = Number(asked.get('cursor') ?? 0)
    const items = Array.from({ length: 100 }, (_, index) => ({
      sku: String(after + index + 1),
      code: `C${after + index + 1}`,
      product: 'p',
      productName: 'Galaxy A17',
      choices: '',
    }))
    return { items, nextCursor: String(after + 100) }
  })
  api.answers('get', STOCK, (asked) => ({
    items: asked.getAll('sku').map((sku) => ({ sku, onHand: 9, reserved: 0, available: 9 })),
  }))

  await show()

  expect(
    screen.getByText('Only the first 5,000 versions on sale were looked at, so more may run low.'),
  ).toBeTruthy()
})

it('says what went wrong, with the reference, when the numbers do not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = shopWith([{ code: 'A17', name: 'Galaxy A17', onHand: 1 }])
  api.refuses('get', STOCK, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})

it('shows boxes in the place of the list while every version is looked at', () => {
  render(<LoadingLowStock />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Low stock')
  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the versions that run low')
})
