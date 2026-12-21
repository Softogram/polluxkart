// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { STATES } from '@/lib/address'
import type { State, Zone } from '@/lib/delivery'
import { standInApi } from '@/test/api'
import DeliveryAreasPage from './page'

const notFound = vi.hoisted(() =>
  vi.fn(() => {
    throw new Error('not found')
  }),
)
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  notFound,
  usePathname: () => '/admin/delivery-areas',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const ZONES = '/api/v1/admin/inventory/delivery-zones'

/** All 36 as the API gives them, in the order of their codes, with what a test changes. */
function shopWith(changes: Partial<Record<State, Partial<Zone>>> = {}, pincodes = 10) {
  const api = standInApi()
  const items = (Object.keys(STATES) as State[]).toSorted().map((state): Zone => ({
    state,
    rule: 'NOT_DECIDED',
    fewestDays: null,
    mostDays: null,
    pincodes,
    version: 0,
    ...changes[state],
  }))
  api.answers('get', ZONES, { items })
  return api
}

const open = async () => render(await DeliveryAreasPage())

const rows = () =>
  within(screen.getByRole('table'))
    .getAllByRole('row')
    .slice(1)
    .map((row) => [...row.querySelectorAll('td')].map((cell) => cell.textContent))

it('lists the 36 states by name, with their pincodes and what shoppers read, in words', async () => {
  shopWith({
    UTTAR_PRADESH: { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4, pincodes: 19312 },
    LADAKH: { rule: 'NOT_DELIVERED' },
    GOA: { rule: 'IN_DAYS', fewestDays: 3, mostDays: 3 },
  })

  await open()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Delivery areas')
  expect(
    screen.getByText(
      'Shoppers in 2 states read how many days delivery takes. 1 state is not delivered to. 33 states are not decided yet, and their shoppers read that we cannot say yet.',
    ),
  ).toBeTruthy()
  expect(rows()).toHaveLength(36)
  expect(rows().map(([name]) => name)).toEqual(
    Object.values(STATES).toSorted((one, other) => one.localeCompare(other, 'en-IN')),
  )
  expect(rows().find(([name]) => name === 'Uttar Pradesh')).toEqual([
    'Uttar Pradesh',
    '19,312',
    '2 to 4 days',
  ])
  expect(rows().find(([name]) => name === 'Goa')).toEqual(['Goa', '10', '3 days'])
  expect(rows().find(([name]) => name === 'Ladakh')).toEqual(['Ladakh', '10', 'Not delivered'])
  expect(rows().find(([name]) => name === 'Kerala')).toEqual(['Kerala', '10', 'Not decided'])
  expect(screen.getByRole('link', { name: 'Uttar Pradesh' }).getAttribute('href')).toBe(
    '/admin/delivery-areas/uttar-pradesh',
  )
  expect(
    screen
      .getByRole('link', { name: 'Dadra and Nagar Haveli and Daman and Diu' })
      .getAttribute('href'),
  ).toBe('/admin/delivery-areas/dadra-and-nagar-haveli-and-daman-and-diu')
  expect(screen.queryByText(/knows no pincodes/)).toBeNull()
})

it('says that every pincode is unknown until somebody brings the directory in', async () => {
  shopWith({}, 0)

  await open()

  expect(
    screen.getByText(/The shop knows no pincodes yet, so every shopper reads that we do not know/),
  ).toBeTruthy()
  expect(screen.getByText(/import-pincodes/)).toBeTruthy()
  expect(rows()).toHaveLength(36)
})

it('never mentions cash on delivery', async () => {
  shopWith({ GOA: { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 } })

  await open()

  expect(document.body.textContent).not.toMatch(/cash/i)
})

it('is not there for somebody who is no admin', async () => {
  const api = standInApi()
  api.refuses('get', ZONES, 'forbidden', 403)

  await expect(open()).rejects.toThrow('not found')
})

it('says what went wrong, with the reference, when the zones do not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', ZONES, 'service_unavailable', 503)

  await open()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})
