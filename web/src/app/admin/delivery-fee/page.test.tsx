// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { DeliveryFee } from '@/lib/delivery-fee'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import DeliveryFeePage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/delivery-fee',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const RULE = '/api/v1/admin/checkout/delivery-fee'

async function show(rule: DeliveryFee) {
  const api = standInApi()
  api.answers('get', RULE, rule)
  render(await DeliveryFeePage())
  return api
}

it('says the rule in words, and offers to change it', async () => {
  await show({ feePaise: 4900, freeFromPaise: 50000, version: 3 })

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Delivery fee')
  const now = within(screen.getByRole('region', { name: 'The rule now' }))
  expect(
    now.getByText(
      'Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free.',
    ),
  ).toBeTruthy()
  const change = within(screen.getByRole('region', { name: 'Change the rule' }))
  expect(change.getByLabelText<HTMLInputElement>('Delivery fee in rupees').value).toBe('49')
  expect(
    change.getByLabelText<HTMLInputElement>('Free delivery from, in rupees (optional)').value,
  ).toBe('500')
})

it('says that delivery is free, as a new shop has it', async () => {
  await show({ feePaise: 0, freeFromPaise: null, version: 0 })

  expect(screen.getByText('Delivery is free for every order.')).toBeTruthy()
})

it('asks the API once, and only for the rule', async () => {
  const api = await show({ feePaise: 0, freeFromPaise: null, version: 0 })

  expect(api.calls.filter((call) => call.includes('/api/v1/admin/'))).toEqual([`GET ${RULE}`])
})

it('says what went wrong, with the reference, when the rule does not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', RULE, 'service_unavailable', 503)

  render(await DeliveryFeePage())

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByLabelText('Delivery fee in rupees')).toBeNull()
})
