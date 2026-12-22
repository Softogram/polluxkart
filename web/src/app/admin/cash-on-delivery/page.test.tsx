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

async function show(rule: CashRule) {
  const api = standInApi()
  api.answers('get', RULE, rule)
  render(await CashOnDeliveryPage())
  return api
}

it('says the rule in words, leads to the areas, and offers to change it', async () => {
  await show({ mostTotalPaise: 2500000, openOrdersMost: 1, feePaise: 4900, version: 3 })

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Cash on Delivery')
  const now = within(screen.getByRole('region', { name: 'The rule now' }))
  expect(
    now.getByText(
      'Orders of up to ₹25,000 may be paid in cash. A shopper may have 1 order on its way at a time that they pay in cash. Paying in cash adds ₹49 to an order.',
    ),
  ).toBeTruthy()
  expect(now.getByRole('link', { name: 'delivery areas' }).getAttribute('href')).toBe(
    '/admin/delivery-areas',
  )
  const change = within(screen.getByRole('region', { name: 'Change the rule' }))
  expect(change.getByLabelText<HTMLInputElement>('Highest total in cash, in rupees').value).toBe(
    '25000',
  )
  expect(change.getByLabelText<HTMLInputElement>('Orders in cash at once').value).toBe('1')
  expect(change.getByLabelText<HTMLInputElement>('Fee for paying in cash, in rupees').value).toBe(
    '49',
  )
})

it('asks the API once, and only for the rule', async () => {
  const api = await show({ mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0, version: 0 })

  expect(api.calls.filter((call) => call.includes('/api/v1/admin/'))).toEqual([`GET ${RULE}`])
})

it('says what went wrong, with the reference, when the rule does not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', RULE, 'service_unavailable', 503)

  render(await CashOnDeliveryPage())

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByLabelText('Orders in cash at once')).toBeNull()
})
