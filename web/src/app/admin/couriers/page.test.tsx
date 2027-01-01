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

it('shows the couriers in a table as the API sends them, with their state and what shoppers get', async () => {
  standInApi().answers('get', COURIERS, {
    items: [
      courier('1', 'Swift Parcels'),
      courier('2', 'Town Post', { trackingPage: null }),
      courier('3', 'Old Courier', { status: 'HIDDEN' }),
    ],
  })

  render(await CouriersPage())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Couriers')
  expect(
    screen.getByText(
      'Who carries your parcels. Each new parcel is given to one of those that are offered.',
    ),
  ).toBeTruthy()
  const table = within(screen.getByRole('table'))
  expect(table.getAllByRole('columnheader').map((head) => head.textContent)).toEqual([
    'Courier',
    'For new parcels',
    'What shoppers get',
    'Change',
  ])
  const rows = table.getAllByRole('row').slice(1)
  expect(
    rows.map((row) =>
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ),
  ).toEqual([
    [
      'Swift Parcels',
      'Offered',
      'A link to follow the parcelcourier.example',
      'Change Swift Parcels',
    ],
    ['Town Post', 'Offered', 'The name and the number, no link', 'Change Town Post'],
    ['Old Courier', 'Hidden', 'A link to follow the parcelcourier.example', 'Change Old Courier'],
  ])
  expect(within(rows[0]!).getByText('Offered').className).toContain('before:bg-success')
  expect(within(rows[2]!).getByText('Hidden').className).not.toContain('bg-success')
  expect(
    within(rows[2]!).getByRole('link', { name: 'Change Old Courier' }).getAttribute('href'),
  ).toBe('/admin/couriers/3')
  expect(screen.getByRole('link', { name: 'Add a courier' }).getAttribute('href')).toBe(
    '/admin/couriers/new',
  )
})

it('shows the same couriers as cards on a phone, each with its way to change it', async () => {
  standInApi().answers('get', COURIERS, {
    items: [courier('1', 'Swift Parcels'), courier('2', 'Town Post', { trackingPage: null })],
  })

  render(await CouriersPage())

  const cards = within(
    screen.getByRole('list', { name: 'Couriers, the offered ones first' }),
  ).getAllByRole('listitem')
  expect(cards.map((card) => card.textContent)).toEqual([
    'Swift ParcelsOfferedA link to follow the parcelcourier.exampleChange Swift Parcels',
    'Town PostOfferedThe name and the number, no linkChange Town Post',
  ])
  expect(
    within(cards[1]!).getByRole('link', { name: 'Change Town Post' }).getAttribute('href'),
  ).toBe('/admin/couriers/2')
})

it('leads to adding the first courier when there is none', async () => {
  standInApi().answers('get', COURIERS, { items: [] })

  render(await CouriersPage())

  expect(screen.getByText('No courier yet')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Add a courier' }).getAttribute('href')).toBe(
    '/admin/couriers/new',
  )
  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.getAllByRole('link', { name: 'Add a courier' })).toHaveLength(1)
})

it('says so when the list cannot be read', async () => {
  standInApi().refuses('get', COURIERS, 'service_unavailable', 503)

  render(await CouriersPage())

  expect(
    screen.getByText(`${SHOP_NAME} is not available for a moment. Please try again soon.`),
  ).toBeTruthy()
})
