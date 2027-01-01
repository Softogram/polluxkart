// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { SpecField } from '@/lib/category'
import type { Product, Sku } from '@/lib/product'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { SkuForm } from './SkuForm'

const push = vi.hoisted(() => vi.fn())
const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh }) }))

beforeEach(() => {
  push.mockClear()
  refresh.mockClear()
})
afterEach(cleanup)

const COLOUR: SpecField = {
  id: 'f1',
  key: 'colour',
  kind: 'CHOICE',
  label: 'Colour',
  group: 'General',
  unit: null,
  choices: ['Black', 'Blue'],
  filterable: true,
  comparable: false,
  variant: true,
  version: 0,
}
const BLACK: Sku = {
  id: 's1',
  code: 'A56-BLACK',
  mrpPaise: 34_999_00,
  pricePaise: 29_999_00,
  weightGrams: 420,
  active: true,
  options: { f1: 'Black' },
}
const DRAFT = { id: 'p1', version: 7, status: 'DRAFT' } as Product
const ON_SALE = { ...DRAFT, status: 'PUBLISHED' } as Product

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/catalog/products/{id}/skus', undefined)
  api.answers('put', '/api/v1/admin/catalog/products/{id}/skus/{sku}', undefined)
  return api
}

async function fill(label: string, text: string) {
  const field = screen.getByLabelText(label)
  await userEvent.clear(field)
  await userEvent.type(field, text)
}
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('adds a version, with amounts in paise', async () => {
  const api = shop()
  render(<SkuForm product={DRAFT} fields={[COLOUR]} />)

  await userEvent.selectOptions(screen.getByLabelText('Colour'), 'Blue')
  await fill('Code', 'a56-blue')
  await fill('MRP in rupees', '34,999')
  await fill('Price in rupees', '29999.50')
  await press('Add the version')

  // Back to the list of versions, which is step 2 of a draft.
  await vi.waitFor(() =>
    expect(push).toHaveBeenCalledExactlyOnceWith('/admin/products/p1/versions'),
  )
  expect(api.calls).toContain('POST /api/v1/admin/catalog/products/p1/skus?version=7')
  expect(api.sent).toEqual([
    {
      code: 'a56-blue',
      mrpPaise: 34_999_00,
      pricePaise: 29_999_50,
      weightGrams: null,
      active: true,
      options: { f1: 'Blue' },
    },
  ])
})

it('stays below the list of versions for the next one, and says which one it added', async () => {
  const api = shop()
  render(<SkuForm product={DRAFT} fields={[COLOUR]} inList />)

  await userEvent.selectOptions(screen.getByLabelText('Colour'), 'Black')
  await fill('Code', 'A56-BLACK')
  await fill('MRP in rupees', '34999')
  await fill('Price in rupees', '29999')
  await press('Add this version')

  await vi.waitFor(() => expect(refresh).toHaveBeenCalledOnce())
  expect(push).not.toHaveBeenCalled()
  expect(screen.getByRole('status').textContent).toBe(
    'A56-BLACK is added. Add the next one, or go on.',
  )
  // Empty again, for the next version.
  expect(screen.getByLabelText<HTMLInputElement>('Code').value).toBe('')
  expect(api.sent).toEqual([
    expect.objectContaining({ code: 'A56-BLACK', options: { f1: 'Black' } }),
  ])
})

it('asks before shoppers see another price, and names both', async () => {
  const api = shop()
  render(<SkuForm product={ON_SALE} sku={BLACK} fields={[COLOUR]} />)

  await fill('Price in rupees', '2999')
  await press('Save')
  const question = within(await screen.findByRole('alertdialog'))
  expect(question.getByText(/^From ₹29,999 to ₹2,999\./)).toBeTruthy()
  await userEvent.click(question.getByRole('button', { name: 'Go back' }))
  expect(api.sent).toEqual([])
  expect(push).not.toHaveBeenCalled()

  await press('Save')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', {
      name: 'Change the price',
    }),
  )
  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.sent).toEqual([expect.objectContaining({ pricePaise: 2_999_00 })])
})

it('does not ask when the price stays, or when nobody sees it yet', async () => {
  shop()
  const { unmount } = render(<SkuForm product={ON_SALE} sku={BLACK} fields={[COLOUR]} />)
  await fill('Weight in grams (optional)', '400')
  await press('Save')
  await vi.waitFor(() => expect(push).toHaveBeenCalledTimes(1))
  unmount()

  render(<SkuForm product={DRAFT} sku={BLACK} fields={[COLOUR]} />)
  await fill('Price in rupees', '100')
  await press('Save')
  await vi.waitFor(() => expect(push).toHaveBeenCalledTimes(2))
})

it('takes a version out of the shop when its box is not ticked', async () => {
  const api = shop()
  render(<SkuForm product={ON_SALE} sku={BLACK} fields={[COLOUR]} />)

  await userEvent.click(screen.getByLabelText('Sell this version, as long as it is in stock'))
  await press('Save')

  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.sent).toEqual([expect.objectContaining({ active: false, pricePaise: 29_999_00 })])
})

it('says next to the price that it is above the MRP', async () => {
  shop().refuses('post', '/api/v1/admin/catalog/products/{id}/skus', 'price_above_mrp', 400)
  render(<SkuForm product={DRAFT} fields={[]} />)

  await fill('Code', 'A56')
  await fill('MRP in rupees', '100')
  await fill('Price in rupees', '200')
  await press('Add the version')

  await vi.waitFor(() =>
    expect(screen.getByLabelText('Price in rupees').getAttribute('aria-invalid')).toBe('true'),
  )
})
