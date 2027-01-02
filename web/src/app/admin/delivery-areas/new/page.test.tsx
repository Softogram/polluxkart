// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import NewAreaPage from './page'

const notFound = vi.hoisted(() =>
  vi.fn(() => {
    throw new Error('not found')
  }),
)
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  notFound,
  usePathname: () => '/admin/delivery-areas/new',
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}))

afterEach(cleanup)

const PLACES = '/api/v1/admin/inventory/delivery-areas/places'

it('asks for a new area, first in the list unless the admin says otherwise', async () => {
  const api = standInApi()
  api.answers('get', PLACES, { items: [] })

  render(await NewAreaPage())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Add a delivery area')
  expect(screen.getByRole('form', { name: 'Add a delivery area' })).toBeTruthy()
  expect(
    screen.getByRole<HTMLInputElement>('radio', {
      name: 'First, so that it answers before every other area',
    }).checked,
  ).toBe(true)
  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'Delivery areasAdd a delivery area',
  )
  await userEvent.click(screen.getByRole('button', { name: /^Districts / }))
  expect(
    screen.getByText('The shop knows no districts until the directory of pincodes is brought in.'),
  ).toBeTruthy()
})

it('is not there for somebody who is no admin', async () => {
  const api = standInApi()
  api.refuses('get', PLACES, 'forbidden', 403)

  await expect(NewAreaPage().then((page) => render(page))).rejects.toThrow('not found')
})
