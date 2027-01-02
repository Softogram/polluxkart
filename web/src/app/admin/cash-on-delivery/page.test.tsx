// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { CashRule } from '@/lib/cash-on-delivery'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import CashOnDeliveryPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/cash-on-delivery',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const RULE = '/api/v1/admin/checkout/cash-on-delivery'
const AREAS = '/api/v1/admin/inventory/delivery-areas'

const area = (name: string, cashOnDelivery: boolean) => ({
  id: `00000000-0000-4000-8000-00000000000${name.length}`,
  name,
  rule: 'IN_DAYS' as const,
  fewestDays: 2,
  mostDays: 3,
  cashOnDelivery,
  everywhereElse: false,
  answersFor: 10,
  coveredAbove: 0,
  covers: { states: 0, districts: 0, pincodes: 10, circles: 0 },
  version: 0,
})

async function show(rule: CashRule, areas: boolean[] | 'fails' = [true, false, true]) {
  const api = standInApi()
  api.answers('get', RULE, rule)
  if (areas === 'fails') api.refuses('get', AREAS, 'service_unavailable', 503)
  else
    api.answers('get', AREAS, {
      items: areas.map((cash, at) => area(`Area ${'x'.repeat(at)}`, cash)),
      pincodes: 30,
      withoutPoint: 0,
      version: 1,
    })
  render(await CashOnDeliveryPage())
  return api
}

it('says the rule in words and in three tiles, with its three questions', async () => {
  await show({ mostTotalPaise: 2500000, openOrdersMost: 1, feePaise: 4900, version: 3 })

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Cash on Delivery')
  expect(screen.getByText('When shoppers may pay the courier at the door.')).toBeTruthy()
  const now = screen.getByRole('region', { name: 'The rule now' })
  expect(now.className).toContain('rounded-xl bg-secondary p-6')
  expect(
    within(now).getByText(
      'Orders of up to ₹25,000 may be paid in cash. A shopper may have 1 order on its way at a time that they pay in cash. Paying in cash adds ₹49 to an order.',
    ).className,
  ).toContain('font-heading text-xl')
  expect(
    within(now)
      .getAllByRole('listitem')
      .map((tile) => tile.textContent),
  ).toEqual([
    'One order, at most₹25,000',
    'On their way at once1 order',
    'Fee for paying in cash₹49',
  ])
  const change = within(screen.getByRole('form', { name: 'Change the rule' }))
  expect(change.getByLabelText<HTMLInputElement>('Highest total in cash, in rupees').value).toBe(
    '25000',
  )
  expect(change.getByLabelText<HTMLInputElement>('Orders in cash at once').value).toBe('1')
  expect(change.getByLabelText<HTMLInputElement>('Fee for paying in cash, in rupees').value).toBe(
    '49',
  )
})

it('says "None" in the tile of a fee that is nothing', async () => {
  await show({ mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0, version: 0 })

  const tiles = within(screen.getByRole('region', { name: 'The rule now' })).getAllByRole(
    'listitem',
  )
  expect(tiles.map((tile) => tile.textContent)).toEqual([
    'One order, at most₹50,000',
    'On their way at once2 orders',
    'Fee for paying in cashNone',
  ])
})

it('shows beside the questions what shoppers read, what the law asks and how many areas offer cash', async () => {
  await show({ mostTotalPaise: 2500000, openOrdersMost: 1, feePaise: 4900, version: 3 })

  const reads = screen.getByRole('region', { name: 'What shoppers read at checkout' })
  expect(reads.className).toContain('bg-secondary')
  expect(
    within(reads).getByText('Pay the courier when the parcel comes. ₹49 more for paying in cash.'),
  ).toBeTruthy()
  expect(
    within(reads).getByText('Cash on Delivery is for orders up to ₹25,000. Please pay online.'),
  ).toBeTruthy()
  expect(
    within(screen.getByRole('region', { name: 'What the law asks' })).getByText(/below ₹2 lakh/),
  ).toBeTruthy()
  const where = within(screen.getByRole('region', { name: 'Where cash is offered' }))
  expect(where.getByText('2 of your areas offer it. That is set area by area.')).toBeTruthy()
  expect(where.getByRole('link', { name: 'To the delivery areas' }).getAttribute('href')).toBe(
    '/admin/delivery-areas',
  )
})

it.each([
  [[true], '1 of your areas offers it. That is set area by area.'],
  [[false, false], 'None of your areas offers it yet. That is set area by area.'],
  ['fails' as const, 'That is set area by area.'],
])('counts the areas that offer cash: %j', async (areas, words) => {
  await show({ mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0, version: 0 }, areas)

  expect(
    within(screen.getByRole('region', { name: 'Where cash is offered' })).getByText(words),
  ).toBeTruthy()
  expect(screen.getByLabelText('Orders in cash at once')).toBeTruthy()
})

it('asks the API for the rule and for the areas, and nothing else', async () => {
  const api = await show({ mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0, version: 0 })

  expect(api.calls.filter((call) => call.includes('/api/v1/admin/')).sort()).toEqual([
    `GET ${RULE}`,
    `GET ${AREAS}`,
  ])
})

it('says what went wrong, with the reference, when the rule does not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', RULE, 'service_unavailable', 503)
  api.answers('get', AREAS, { items: [], pincodes: 0, withoutPoint: 0, version: 0 })

  render(await CashOnDeliveryPage())

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByLabelText('Orders in cash at once')).toBeNull()
})
