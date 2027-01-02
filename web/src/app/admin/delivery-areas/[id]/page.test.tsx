// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import '@/test/dialog'
import type { Detail } from '@/lib/delivery-areas'
import { standInApi } from '@/test/api'
import AreaPage from './page'

const notFound = vi.hoisted(() =>
  vi.fn(() => {
    throw new Error('not found')
  }),
)
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  notFound,
  usePathname: () => '/admin/delivery-areas/a',
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}))

afterEach(cleanup)

const AREA = '/api/v1/admin/inventory/delivery-areas/{id}'
const PLACES = '/api/v1/admin/inventory/delivery-areas/places'

const place = { district: 'Northfield', state: 'UTTAR_PRADESH' } as const
const CITY: Detail = {
  id: 'a',
  name: 'Lucknow city',
  everywhereElse: false,
  rule: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 2,
  cashOnDelivery: true,
  version: 2,
  parts: {
    states: [],
    districts: [],
    pincodes: ['999001', '999990'],
    circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15000, pincodes: 2 }],
  },
  answersFor: 150,
  answered: [
    { pincode: '999001', latitude: 26.82, longitude: 80.92, ...place },
    { pincode: '999002', latitude: null, longitude: null, ...place },
  ],
  unknownPincodes: ['999990'],
}

function shopWith(area: Detail) {
  const api = standInApi()
  api.answers('get', AREA, area)
  api.answers('get', PLACES, { items: [] })
  return api
}

const open = async (id = 'a') =>
  render(await AreaPage({ params: Promise.resolve({ id }), searchParams: Promise.resolve({}) }))

it('shows what an area promises, the first pincodes that it answers for, and its form', async () => {
  const api = shopWith(CITY)

  await open()

  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'Delivery areasLucknow city',
  )
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Lucknow city')
  expect(screen.getByText('2 days').className).toContain('before:bg-success')
  expect(screen.getAllByText('Cash on Delivery').length).toBeGreaterThan(0)
  expect(screen.getByText('It answers for 150 pincodes now.')).toBeTruthy()
  expect(screen.getByText('The first 2 pincodes that it answers for')).toBeTruthy()
  expect([...document.querySelectorAll('details li')].map((item) => item.textContent)).toEqual([
    '999001 Northfield, Uttar Pradesh',
    '999002 Northfield, Uttar Pradesh',
  ])
  expect(
    screen.getByText(
      'The directory does not have this pincode of its list: 999990. It answers nothing until an import brings it.',
    ),
  ).toBeTruthy()
  expect(screen.getByRole('form', { name: 'Change Lucknow city' })).toBeTruthy()
  const goes = within(screen.getByRole('region', { name: 'If it must go' }))
  expect(goes.getByText('You see first where its pincodes go.')).toBeTruthy()
  expect(goes.getByRole('button', { name: 'Delete the area' })).toBeTruthy()
  expect(
    within(screen.getByRole('region', { name: 'What shoppers will read' })).getByText(
      'Delivery to Northfield, Uttar Pradesh in 2 days. Cash on Delivery is available.',
    ),
  ).toBeTruthy()
  expect(api.calls).toEqual([`GET /api/v1/admin/inventory/delivery-areas/a`, `GET ${PLACES}`])
})

it('gives Everywhere else only its promise, and nothing to delete', async () => {
  shopWith({
    ...CITY,
    id: 'rest',
    name: 'Everywhere else',
    everywhereElse: true,
    rule: 'NOT_DECIDED',
    fewestDays: null,
    mostDays: null,
    cashOnDelivery: false,
    parts: { states: [], districts: [], pincodes: [], circles: [] },
    answersFor: 2,
    unknownPincodes: [],
  })

  await open('rest')

  expect(
    screen.getByText('It answers for 2 pincodes now. These are the pincodes that no area covers.'),
  ).toBeTruthy()
  expect(screen.getByText('Every pincode that it answers for')).toBeTruthy()
  expect(
    screen.getByRole('region', { name: 'Do we deliver to every pincode that no area covers?' }),
  ).toBeTruthy()
  expect(
    within(screen.getByRole('region', { name: 'What shoppers will read' })).getByText(
      'We cannot say yet how long delivery to Northfield, Uttar Pradesh takes.',
    ),
  ).toBeTruthy()
  expect(screen.getByRole('form', { name: 'Change Everywhere else' })).toBeTruthy()
  expect(screen.queryByLabelText('Name')).toBeNull()
  expect(screen.queryByRole('button', { name: 'Delete the area' })).toBeNull()
  // The menu leads to the page of the rule of cash (#134), which is not this area's.
  expect(screen.getByRole('main').textContent).not.toMatch(/Cash on Delivery(?! here)/)
})

it.each([
  ['area_not_found', 404],
  ['validation_failed', 400],
  ['forbidden', 403],
] as const)('is not there when the API answers %s', async (code, status) => {
  const api = standInApi()
  api.refuses('get', AREA, code, status)
  api.answers('get', PLACES, { items: [] })

  await expect(open()).rejects.toThrow('not found')
})
