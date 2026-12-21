// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { STATES } from '@/lib/address'
import type { State, Zone } from '@/lib/delivery'
import { standInApi } from '@/test/api'
import DeliveryZonePage from './page'

const notFound = vi.hoisted(() =>
  vi.fn(() => {
    throw new Error('not found')
  }),
)
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  notFound,
  usePathname: () => '/admin/delivery-areas/goa',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const ZONES = '/api/v1/admin/inventory/delivery-zones'

function shopWith(goa: Partial<Zone> = {}) {
  const api = standInApi()
  const items = (Object.keys(STATES) as State[]).map((state): Zone => ({
    state,
    rule: 'NOT_DECIDED',
    fewestDays: null,
    mostDays: null,
    pincodes: 2,
    version: 0,
    ...(state === 'GOA' ? goa : {}),
  }))
  api.answers('get', ZONES, { items })
  return api
}

const show = async (state: string) =>
  render(
    await DeliveryZonePage({
      params: Promise.resolve({ state }),
      searchParams: Promise.resolve({}),
    }),
  )

it('shows what holds for the state, and how many pincodes it holds for', async () => {
  shopWith({ rule: 'IN_DAYS', fewestDays: 2, mostDays: 4, pincodes: 1234 })

  await show('goa')

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Goa')
  expect(
    screen.getByText(
      'The shop knows 1,234 pincodes in Goa. What you choose here holds for all of them.',
    ),
  ).toBeTruthy()
  expect(
    screen.getByRole<HTMLInputElement>('radio', { name: 'Yes, in a number of days' }).checked,
  ).toBe(true)
  expect(screen.getByLabelText<HTMLInputElement>('Fewest days').value).toBe('2')
  expect(screen.getByLabelText<HTMLInputElement>('Most days').value).toBe('4')
  expect(
    screen.getByRole('link', { name: 'Back to the delivery areas' }).getAttribute('href'),
  ).toBe('/admin/delivery-areas')
})

it.each([
  [0, 'The shop knows no pincode in Goa yet.'],
  [1, 'The shop knows one pincode in Goa. What you choose here holds for all of them.'],
])('counts %i pincodes in words', async (pincodes, sentence) => {
  shopWith({ pincodes })

  await show('goa')

  expect(screen.getByText(sentence)).toBeTruthy()
})

it.each(['atlantis', 'GOA', 'Goa', 'uttar_pradesh'])(
  'is not there for "%s", without asking the shop',
  async (slug) => {
    const api = standInApi()

    await expect(show(slug)).rejects.toThrow('not found')
    expect(api.calls).toEqual([])
  },
)

it('is not there for somebody who is no admin', async () => {
  const api = standInApi()
  api.refuses('get', ZONES, 'forbidden', 403)

  await expect(show('goa')).rejects.toThrow('not found')
  expect(api.calls).toEqual([`GET ${ZONES}`])
})
