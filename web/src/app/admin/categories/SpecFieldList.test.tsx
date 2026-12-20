// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Category, SpecField } from '@/lib/category'
import { standInApi } from '@/test/api'
import { DeleteCategory } from './DeleteCategory'
import { SpecFieldList } from './SpecFieldList'

const { push, refresh } = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }))
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh }) }))

// The test environment has no showModal.
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}

beforeEach(() => void vi.clearAllMocks())
afterEach(cleanup)

const COLOUR: SpecField = {
  id: '4',
  version: 0,
  key: 'colour',
  kind: 'CHOICE',
  label: 'Colour',
  group: 'Body',
  unit: null,
  choices: ['Black', 'Blue'],
  filterable: true,
  comparable: false,
  variant: true,
}
const STORAGE: SpecField = {
  ...COLOUR,
  id: '5',
  key: 'storage',
  kind: 'NUMBER',
  label: 'Storage',
  unit: 'GB',
  choices: [],
  variant: false,
}
const PHONES: Category = {
  id: '1',
  version: 0,
  slug: 'phones',
  name: 'Phones',
  parent: null,
  hsnCode: null,
  gstRateBps: null,
}

function shop() {
  const api = standInApi()
  api.answers('delete', '/api/v1/admin/catalog/categories/{id}', undefined)
  api.answers('delete', '/api/v1/admin/catalog/categories/{id}/fields/{field}', undefined)
  api.answers('post', '/api/v1/admin/catalog/categories/{id}/fields/{field}/move-up', undefined)
  return api
}

const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('shows what each specification is, and what shoppers can do with it', () => {
  render(<SpecFieldList category="1" fields={[COLOUR, STORAGE]} />)

  const [colour, storage] = screen.getAllByRole('listitem')
  expect(colour!.textContent).toContain('ColourFilterVersions')
  expect(colour!.textContent).toContain('Black, Blue')
  expect(storage!.textContent).toContain('A number in GB')
  expect(storage!.textContent).not.toContain('Versions')
  // The first one is at the top already.
  expect(within(colour!).queryByRole('button', { name: /^Move up/ })).toBeNull()
})

it('leads to the first one', () => {
  render(<SpecFieldList category="1" fields={[]} />)

  const link = screen.getByRole('link', { name: 'Add a specification' })
  expect(link.getAttribute('href')).toBe('/admin/categories/1/specifications/new')
})

it('moves one up', async () => {
  const api = shop()
  render(<SpecFieldList category="1" fields={[COLOUR, STORAGE]} />)

  await press('Move up Storage')

  expect(await screen.findByText('Storage is one place higher now.')).toBeTruthy()
  expect(api.calls).toContain('POST /api/v1/admin/catalog/categories/1/fields/5/move-up')
  expect(refresh).toHaveBeenCalledOnce()
})

it('deletes one only after a question', async () => {
  const api = shop()
  render(<SpecFieldList category="1" fields={[COLOUR, STORAGE]} />)

  await press('Delete Colour')
  expect(api.calls).toEqual([])
  await press('Delete the specification')

  expect(await screen.findByText('Colour is deleted.')).toBeTruthy()
  expect(api.calls).toContain('DELETE /api/v1/admin/catalog/categories/1/fields/4')
})

it('deletes a category only after a question, and goes back to the others', async () => {
  const api = shop()
  render(<DeleteCategory category={PHONES} />)

  await press('Delete the category')
  expect(api.calls).toEqual([])
  const question = within(screen.getByRole('alertdialog'))
  await userEvent.click(question.getByRole('button', { name: 'Delete the category' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/categories'))
})

it('says why a category cannot be deleted', async () => {
  shop().refuses('delete', '/api/v1/admin/catalog/categories/{id}', 'category_in_use', 409)
  render(<DeleteCategory category={PHONES} />)

  await press('Delete the category')
  const question = within(screen.getByRole('alertdialog'))
  await userEvent.click(question.getByRole('button', { name: 'Delete the category' }))

  expect((await screen.findByRole('alert')).textContent).toContain('Move or delete')
  expect(push).not.toHaveBeenCalled()
})
