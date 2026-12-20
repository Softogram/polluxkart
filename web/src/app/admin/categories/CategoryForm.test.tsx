// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Category } from '@/lib/category'
import { standInApi } from '@/test/api'
import { CategoryForm } from './CategoryForm'

const { push, refresh } = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }))
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh }) }))

beforeEach(() => void vi.clearAllMocks())
afterEach(cleanup)

const ACCESSORIES: Category = {
  id: '1',
  version: 0,
  slug: 'accessories',
  name: 'Accessories',
  parent: null,
  hsnCode: null,
  gstRateBps: null,
}
const CHARGERS: Category = {
  id: '2',
  version: 3,
  slug: 'chargers',
  name: 'Chargers',
  parent: '1',
  hsnCode: '8504',
  gstRateBps: 1800,
}

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/catalog/categories', { id: '7' })
  api.answers('put', '/api/v1/admin/catalog/categories/{id}', undefined)
  return api
}

const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('adds a category, and goes on to its specifications', async () => {
  const api = shop()
  render(<CategoryForm parents={[ACCESSORIES]} />)

  await userEvent.type(screen.getByLabelText('Name'), 'Chargers')
  await userEvent.selectOptions(
    screen.getByLabelText('Inside another category (optional)'),
    'Accessories',
  )
  await userEvent.type(screen.getByLabelText('GST rate in percent (optional)'), '18')
  await press('Add the category')

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/categories/7'))
  expect(api.sent).toEqual([{ name: 'Chargers', parent: '1', hsnCode: '', gstRateBps: 1800 }])
})

it('changes a category, begins with what it was, and says that it is saved', async () => {
  const api = shop()
  render(<CategoryForm category={CHARGERS} parents={[ACCESSORIES]} />)

  await userEvent.type(screen.getByLabelText('Name'), ' and cables')
  await userEvent.selectOptions(
    screen.getByLabelText('Inside another category (optional)'),
    'No, it stands by itself',
  )
  await press('Save')

  expect(await screen.findByText('Saved.')).toBeTruthy()
  expect(refresh).toHaveBeenCalledOnce()
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/categories/2?version=3')
  expect(api.sent).toEqual([
    { name: 'Chargers and cables', parent: null, hsnCode: '8504', gstRateBps: 1800 },
  ])
})

it.each(['eighteen', '18%', '-1', '1.234'])('does not send a GST rate of %s', async (rate) => {
  const api = shop()
  render(<CategoryForm parents={[]} />)

  await userEvent.type(screen.getByLabelText('Name'), 'Chargers')
  await userEvent.type(screen.getByLabelText('GST rate in percent (optional)'), rate)
  await press('Add the category')

  expect(screen.getByText('This does not look right. Please check it.')).toBeTruthy()
  expect(api.calls).toEqual([])
})

it.each([
  ['category_exists', 409, 'Name'],
  ['name_without_letters', 400, 'Name'],
  ['category_too_deep', 409, 'Inside another category (optional)'],
] as const)('shows %s next to its field', async (code, status, field) => {
  shop().refuses('post', '/api/v1/admin/catalog/categories', code, status)
  render(<CategoryForm parents={[]} />)

  await userEvent.type(screen.getByLabelText('Name'), 'Phones')
  await press('Add the category')

  await vi.waitFor(() =>
    expect(screen.getByLabelText(field).getAttribute('aria-invalid')).toBe('true'),
  )
  expect(push).not.toHaveBeenCalled()
})

it('keeps what was typed when somebody else was faster', async () => {
  shop().refuses('put', '/api/v1/admin/catalog/categories/{id}', 'concurrent_update', 409)
  render(<CategoryForm category={CHARGERS} parents={[ACCESSORIES]} />)

  await userEvent.type(screen.getByLabelText('Name'), ' and cables')
  await press('Save')

  expect((await screen.findByRole('alert')).textContent).toContain('load the page again')
  expect(screen.queryByText('Saved.')).toBeNull()
  expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('Chargers and cables')
  expect(refresh).not.toHaveBeenCalled()
})
