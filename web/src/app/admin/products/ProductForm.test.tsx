// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Category } from '@/lib/category'
import type { Product } from '@/lib/product'
import { standInApi } from '@/test/api'
import { ProductForm } from './ProductForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }))

beforeEach(() => void push.mockClear())
afterEach(cleanup)

const PHONES: Category = {
  id: 'c1',
  slug: 'phones',
  name: 'Phones',
  parent: null,
  hsnCode: '8517',
  gstRateBps: 1800,
  version: 0,
}
const CABLES: Category = { ...PHONES, id: 'c2', slug: 'cables', name: 'Cables', hsnCode: '8544' }
const CHOICES = {
  categories: [PHONES, CABLES],
  countries: [
    { code: 'IN', name: 'India' },
    { code: 'CN', name: 'China' },
  ],
  brands: [{ id: 'b1', slug: 'samsung', name: 'Samsung', version: 0 }],
}
const GALAXY: Product = {
  id: 'p1',
  slug: 'samsung-galaxy-a56',
  status: 'DRAFT',
  version: 7,
  wasShown: false,
  missing: ['VERSION'],
  name: 'Galaxy A56',
  category: 'c1',
  brand: 'b1',
  modelNumber: null,
  description: null,
  warrantyMonths: 12,
  hsnCode: '85171300',
  gstRateBps: 1800,
  countryOfOrigin: 'CN',
  maker: 'Acme, Pune',
  pieces: 2,
  specifications: [],
  skus: [],
  pictures: [],
}

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/catalog/products', { id: 'p9' })
  api.answers('put', '/api/v1/admin/catalog/products/{id}', undefined)
  return api
}

const valueOf = (label: string) => screen.getByLabelText<HTMLInputElement>(label).value

async function fillTheNeeded() {
  await userEvent.type(screen.getByLabelText('Name'), 'Galaxy A56')
  await userEvent.selectOptions(screen.getByLabelText('Category'), 'Phones')
  await userEvent.selectOptions(screen.getByLabelText('Brand'), 'Samsung')
}

it('adds a product that begins with the tax of its category', async () => {
  const api = shop()
  render(<ProductForm {...CHOICES} />)

  await userEvent.type(screen.getByLabelText('Name'), 'Galaxy A56')
  await userEvent.selectOptions(screen.getByLabelText('Category'), 'Cables')
  expect(valueOf('HSN code')).toBe('8544')
  const law = screen.getByRole('region', { name: 'What the law asks for' })
  for (const field of ['HSN code', 'GST rate in percent', 'Country where it was made']) {
    expect(within(law).getByLabelText(field)).toBeTruthy()
  }
  await userEvent.selectOptions(screen.getByLabelText('Category'), 'Phones')
  await userEvent.selectOptions(screen.getByLabelText('Brand'), 'Samsung')
  await userEvent.click(screen.getByRole('button', { name: 'Add the product' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/products/p9'))
  expect(api.sent).toEqual([
    {
      name: 'Galaxy A56',
      category: 'c1',
      brand: 'b1',
      modelNumber: '',
      description: '',
      warrantyMonths: null,
      hsnCode: '8517',
      gstRateBps: 1800,
      countryOfOrigin: '',
      maker: '',
      pieces: 1,
    },
  ])
})

it('changes the version that the admin has read, and keeps its tax', async () => {
  const api = shop()
  render(<ProductForm product={GALAXY} {...CHOICES} />)

  await userEvent.selectOptions(screen.getByLabelText('Category'), 'Cables')
  expect(valueOf('HSN code')).toBe('85171300')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/products/p1?version=7')
  expect(api.sent).toEqual([
    expect.objectContaining({
      category: 'c2',
      warrantyMonths: 12,
      countryOfOrigin: 'CN',
      pieces: 2,
    }),
  ])
})

it('shows the description as shoppers will see it', async () => {
  render(<ProductForm {...CHOICES} />)
  const preview = screen.getByRole('region', { name: 'What shoppers will see' })
  expect(preview.textContent).toContain('The description shows here as you type it.')

  await userEvent.type(screen.getByLabelText('Description (optional)'), '- 5G{enter}- NFC')

  expect([...preview.querySelectorAll('li')].map((li) => li.textContent)).toEqual(['5G', 'NFC'])
  expect(preview.textContent).not.toContain('as you type')
})

it('goes on to the versions of a new draft, or to the drafts to stop there', async () => {
  const api = shop()
  const { unmount } = render(<ProductForm {...CHOICES} step={0} />)
  await fillTheNeeded()
  await userEvent.click(screen.getByRole('button', { name: 'Save, and go on to the versions' }))
  await vi.waitFor(() =>
    expect(push).toHaveBeenCalledExactlyOnceWith('/admin/products/p9/versions'),
  )
  expect(api.calls).toContain('POST /api/v1/admin/catalog/products')
  unmount()

  render(<ProductForm product={GALAXY} {...CHOICES} step={0} />)
  expect(screen.getByText('It stays a draft. Only admins see it.')).toBeTruthy()
  await userEvent.click(screen.getByRole('button', { name: 'Save and stop here' }))
  await vi.waitFor(() => expect(push).toHaveBeenLastCalledWith('/admin/products?status=DRAFT'))
})

it('says what to do when somebody else was quicker', async () => {
  shop().refuses('put', '/api/v1/admin/catalog/products/{id}', 'concurrent_update', 409)
  render(<ProductForm product={GALAXY} {...CHOICES} />)

  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  expect((await screen.findByRole('alert')).textContent).toMatch(/^Somebody changed this/)
  expect(push).not.toHaveBeenCalled()
})
