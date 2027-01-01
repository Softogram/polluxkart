// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { BrandForm, DeleteBrand, type Brand } from './BrandForm'
import { BrandList } from './BrandList'

const { push, refresh } = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }))
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh }) }))

beforeEach(() => void vi.clearAllMocks())
afterEach(cleanup)

const BOAT: Brand = { id: '3', version: 2, slug: 'boat', name: 'boAt' }

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/catalog/brands', { id: '7' })
  api.answers('put', '/api/v1/admin/catalog/brands/{id}', undefined)
  api.answers('delete', '/api/v1/admin/catalog/brands/{id}', undefined)
  return api
}

const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('adds a brand above the list, and stays there for the next one', async () => {
  const api = shop()
  render(<BrandForm />)

  await userEvent.type(screen.getByLabelText('Name'), ' OnePlus ')
  await press('Add the brand')

  expect(await screen.findByText('OnePlus is added.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('OnePlus is added.')
  expect(api.sent).toEqual([{ name: ' OnePlus ' }])
  expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('')
  expect(refresh).toHaveBeenCalledOnce()
  expect(push).not.toHaveBeenCalled()
})

it('renames a brand, and begins with its name', async () => {
  const api = shop()
  render(<BrandForm brand={BOAT} />)

  await userEvent.type(screen.getByLabelText('Name'), ' India')
  await press('Save')

  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/brands/3?version=2')
  expect(api.sent).toEqual([{ name: 'boAt India' }])
})

it.each([
  ['brand_exists', 409, /^There is a brand with this name or web address already/],
  ['name_without_letters', 400, /^Please use at least one letter/],
] as const)('shows %s next to the name', async (code, status, sentence) => {
  shop().refuses('post', '/api/v1/admin/catalog/brands', code, status)
  render(<BrandForm />)

  await userEvent.type(screen.getByLabelText('Name'), 'BOAT')
  await press('Add the brand')

  expect(await screen.findByText(sentence)).toBeTruthy()
  expect(screen.getByLabelText('Name').getAttribute('aria-invalid')).toBe('true')
  expect(push).not.toHaveBeenCalled()
})

it('keeps what was typed when somebody else was faster', async () => {
  shop().refuses('put', '/api/v1/admin/catalog/brands/{id}', 'concurrent_update', 409)
  render(<BrandForm brand={BOAT} />)

  await userEvent.type(screen.getByLabelText('Name'), ' India')
  await press('Save')

  expect((await screen.findByRole('alert')).textContent).toContain('load the page again')
  expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('boAt India')
  expect(push).not.toHaveBeenCalled()
})

it('deletes a brand only after a question', async () => {
  const api = shop()
  render(<DeleteBrand brand={BOAT} />)

  await press('Delete the brand')
  expect(api.calls).toEqual([])
  const question = within(screen.getByRole('alertdialog'))
  expect(question.getByText(/^boAt will be gone/)).toBeTruthy()
  await userEvent.click(question.getByRole('button', { name: 'Delete the brand' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/brands'))
})

it('stays on the page, and says why, when a brand cannot be deleted', async () => {
  shop().refuses('delete', '/api/v1/admin/catalog/brands/{id}', 'brand_not_found', 404)
  render(<DeleteBrand brand={BOAT} />)

  await press('Delete the brand')
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete the brand' }),
  )

  expect((await screen.findByRole('alert')).textContent).toBe('This brand does not exist any more.')
  expect(push).not.toHaveBeenCalled()
})

const OTHERS: Brand[] = [BOAT, { id: '4', version: 0, slug: 'oneplus', name: 'OnePlus' }]
const table = () => within(screen.getByRole('table'))

it('lists each brand with its web address, and leads to renaming it', () => {
  render(<BrandList brands={OTHERS} />)

  expect(screen.getByRole('heading', { name: '2 brands' })).toBeTruthy()
  expect(
    table()
      .getAllByRole('row')
      .map((row) => row.textContent),
  ).toEqual([
    'BrandWeb addressChange',
    'boAt/brands/boatRename boAtDelete boAt',
    'OnePlus/brands/oneplusRename OnePlusDelete OnePlus',
  ])
  expect(table().getByRole('link', { name: 'Rename boAt' }).getAttribute('href')).toBe(
    '/admin/brands/3',
  )
  // The same on a phone, one card for each.
  expect(
    within(screen.getByRole('list', { name: 'Brands, from A to Z' }))
      .getAllByRole('listitem')
      .map((card) => card.textContent),
  ).toEqual([
    'boAt/brands/boatRename boAtDelete boAt',
    'OnePlus/brands/oneplusRename OnePlusDelete OnePlus',
  ])
})

it('says one brand in its own words', () => {
  render(<BrandList brands={[BOAT]} />)

  expect(screen.getByRole('heading', { name: 'One brand' })).toBeTruthy()
})

it('deletes a brand of the list only after a question, and says so where the row was', async () => {
  const api = shop()
  render(<BrandList brands={OTHERS} />)

  await userEvent.click(table().getByRole('button', { name: 'Delete OnePlus' }))
  expect(api.calls).toEqual([])
  const question = within(screen.getByRole('alertdialog'))
  expect(question.getByText(/^OnePlus will be gone/)).toBeTruthy()
  await userEvent.click(question.getByRole('button', { name: 'Delete the brand' }))

  expect(await screen.findByText('OnePlus is deleted.')).toBeTruthy()
  expect(api.calls).toContain('DELETE /api/v1/admin/catalog/brands/4')
  expect(document.activeElement).toBe(screen.getByRole('heading', { name: '2 brands' }))
  expect(refresh).toHaveBeenCalledOnce()
})

it('says why a brand of the list stays', async () => {
  shop().refuses('delete', '/api/v1/admin/catalog/brands/{id}', 'brand_in_use', 409)
  render(<BrandList brands={OTHERS} />)

  await userEvent.click(table().getByRole('button', { name: 'Delete boAt' }))
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete the brand' }),
  )

  expect((await screen.findByRole('alert')).textContent).toMatch(/product/)
  expect(screen.getByRole('status').textContent).toBe('')
})

it('says that there is no brand yet, and where to add one', () => {
  render(<BrandList brands={[]} />)

  expect(screen.getByRole('heading', { name: 'No brand yet' })).toBeTruthy()
  expect(screen.getByText(/Add those that you sell, in the box above/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})
