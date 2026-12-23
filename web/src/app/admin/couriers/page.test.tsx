// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import type { Courier } from './CourierForm'
import CouriersPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/couriers',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const COURIERS = '/api/v1/admin/shipping/couriers'

const courier = (id: string, name: string, more: Partial<Courier> = {}): Courier => ({
  id,
  version: 0,
  name,
  trackingPage: 'https://courier.example/track/{number}',
  status: 'OFFERED',
  ...more,
})

it('lists the couriers as the API sends them, and marks the hidden ones and those without a page', async () => {
  standInApi().answers('get', COURIERS, {
    items: [
      courier('1', 'Swift Parcels'),
      courier('2', 'Town Post', { trackingPage: null }),
      courier('3', 'Old Courier', { status: 'HIDDEN' }),
    ],
  })

  render(await CouriersPage())

  const main = within(screen.getByRole('main'))
  const rows = within(main.getByRole('list')).getAllByRole('listitem')
  expect(rows.map(({ textContent }) => textContent)).toEqual([
    'Swift Parcels',
    'Town PostNo tracking page',
    'Old CourierHidden',
  ])
  expect(within(rows[2]!).getByRole('link').getAttribute('href')).toBe('/admin/couriers/3')
  expect(screen.getByRole('link', { name: 'Add a courier' }).getAttribute('href')).toBe(
    '/admin/couriers/new',
  )
})

it('leads to adding the first courier when there is none', async () => {
  standInApi().answers('get', COURIERS, { items: [] })

  render(await CouriersPage())

  expect(screen.getByText('No courier yet')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Add a courier' }).getAttribute('href')).toBe(
    '/admin/couriers/new',
  )
  expect(within(screen.getByRole('main')).queryByRole('list')).toBeNull()
})

it('says so when the list cannot be read', async () => {
  standInApi().refuses('get', COURIERS, 'service_unavailable', 503)

  render(await CouriersPage())

  expect(
    screen.getByText(`${SHOP_NAME} is not available for a moment. Please try again soon.`),
  ).toBeTruthy()
})
