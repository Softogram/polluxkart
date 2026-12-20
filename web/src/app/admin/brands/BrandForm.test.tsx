// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { BrandForm, DeleteBrand, type Brand } from './BrandForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }))

// The test environment has no showModal.
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}

beforeEach(() => void push.mockClear())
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

it('adds a brand, and goes back to the others', async () => {
  const api = shop()
  render(<BrandForm />)

  await userEvent.type(screen.getByLabelText('Name'), 'OnePlus')
  await press('Add the brand')

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/brands'))
  expect(api.sent).toEqual([{ name: 'OnePlus' }])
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
