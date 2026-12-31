// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Category, SpecField } from '@/lib/category'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { DeleteCategory } from './DeleteCategory'
import { DeleteSpecField } from './DeleteSpecField'
import { SpecFieldList } from './SpecFieldList'

const { push, refresh } = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }))
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh }) }))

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
  comparable: true,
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
/** The table, for a laptop. The cards for a phone say the same, and only CSS shows one of them. */
const table = () => within(screen.getByRole('table'))
const rows = () =>
  table()
    .getAllByRole('row')
    .slice(1)
    .map((row) => row.textContent)

it('shows what each specification is, and what shoppers can do with it, under its heading', () => {
  render(<SpecFieldList category="1" fields={[COLOUR, STORAGE]} />)

  expect(rows()).toEqual([
    'Body',
    'ColourBlack, BlueFilterChoose a versionChange Colour',
    'StorageA number in GBFilterCompareChange Storage',
  ])
  // The first one is at the top already.
  expect(
    table()
      .getAllByRole('button', { name: /^Move up/ })
      .map((one) => one.ariaLabel),
  ).toEqual(['Move up Storage'])
  expect(table().getByRole('link', { name: 'Change Colour' }).getAttribute('href')).toBe(
    '/admin/categories/1/specifications/4',
  )
  const cards = within(
    screen.getByRole('list', { name: 'Specifications, in the order that shoppers see' }),
  ).getAllByRole('listitem', { name: undefined })
  expect(cards[0]!.textContent).toContain('Colour · Body')
})

it('says that shoppers can only read one that they can neither filter nor compare', () => {
  render(
    <SpecFieldList
      category="1"
      fields={[{ ...STORAGE, kind: 'TEXT', unit: null, filterable: false, comparable: false }]}
    />,
  )

  expect(rows()[1]).toBe('StorageA text of any kindRead itChange Storage')
})

it('shows a heading again where the order goes back to it, because there they stand apart', () => {
  const battery = { ...STORAGE, id: '6', key: 'battery', label: 'Battery', group: 'Power' }
  render(<SpecFieldList category="1" fields={[COLOUR, battery, STORAGE]} />)

  expect(rows().filter((row) => !row.includes('Change'))).toEqual(['Body', 'Power', 'Body'])
})

it('leads to the first one', () => {
  render(<SpecFieldList category="1" fields={[]} />)

  const link = screen.getByRole('link', { name: 'Add a specification' })
  expect(link.getAttribute('href')).toBe('/admin/categories/1/specifications/new')
  expect(screen.queryByRole('table')).toBeNull()
})

it('moves one up', async () => {
  const api = shop()
  render(<SpecFieldList category="1" fields={[COLOUR, STORAGE]} />)

  await userEvent.click(table().getByRole('button', { name: 'Move up Storage' }))

  expect(await screen.findByText('Storage is one place higher now.')).toBeTruthy()
  expect(api.calls).toContain('POST /api/v1/admin/catalog/categories/1/fields/5/move-up')
  expect(refresh).toHaveBeenCalledOnce()
})

it('deletes one on its own page, only after a question, and goes back to the category', async () => {
  const api = shop()
  render(<DeleteSpecField category="1" field={COLOUR} />)

  await press('Delete the specification')
  expect(api.calls).toEqual([])
  const question = within(screen.getByRole('alertdialog'))
  expect(question.getByText(/no longer see Colour on any product/)).toBeTruthy()
  await userEvent.click(question.getByRole('button', { name: 'Delete the specification' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/categories/1'))
  expect(api.calls).toContain('DELETE /api/v1/admin/catalog/categories/1/fields/4')
})

it('says why a specification stays', async () => {
  const api = shop()
  api.refuses(
    'delete',
    '/api/v1/admin/catalog/categories/{id}/fields/{field}',
    'spec_field_in_use',
    409,
  )
  render(<DeleteSpecField category="1" field={COLOUR} />)

  await press('Delete the specification')
  const question = within(screen.getByRole('alertdialog'))
  await userEvent.click(question.getByRole('button', { name: 'Delete the specification' }))

  expect((await screen.findByRole('alert')).textContent).toContain('so it stays')
  expect(push).not.toHaveBeenCalled()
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
