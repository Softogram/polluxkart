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

it('says the rule in words and in tiles, with its questions and what the checkout shows', async () => {
  await show({ feePaise: 4900, freeFromPaise: 50000, version: 3 })

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Delivery fee')
  expect(screen.getByText('What an order pays for delivery, in the whole shop.')).toBeTruthy()
  const now = screen.getByRole('region', { name: 'The rule now' })
  expect(now.className).toContain('rounded-xl bg-secondary p-6')
  expect(
    within(now).getByText(
      'Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free.',
    ).className,
  ).toContain('font-heading text-xl')
  expect(
    within(now)
      .getAllByRole('listitem')
      .map((tile) => tile.textContent),
  ).toEqual(['Below ₹500₹49', '₹500 or moreFree'])
  expect(within(now).getByRole('list').className).toContain('lg:grid-cols-2')
  const change = within(screen.getByRole('form', { name: 'Change the rule' }))
  expect(change.getByLabelText<HTMLInputElement>('Delivery fee in rupees').value).toBe('49')
  expect(change.getByLabelText<HTMLInputElement>('Free delivery from, in rupees').value).toBe('500')
  const reads = screen.getByRole('region', { name: 'What shoppers read at checkout' })
  expect(reads.parentElement?.className).toContain('lg:w-80')
  expect([...reads.querySelectorAll('.rounded-lg')].map((slip) => slip.textContent)).toEqual([
    'Goods below ₹500Delivery₹49Free delivery on orders of ₹500 or more.',
    'Goods of ₹500 or moreDeliveryFreeFree delivery on orders of ₹500 or more.',
  ])
})

it('says that delivery is free, as a new shop has it, in one tile and one line of the checkout', async () => {
  await show({ feePaise: 0, freeFromPaise: null, version: 0 })

  const now = within(screen.getByRole('region', { name: 'The rule now' }))
  expect(now.getByText('Delivery is free for every order.')).toBeTruthy()
  expect(now.getAllByRole('listitem').map((tile) => tile.textContent)).toEqual(['Every orderFree'])
  const reads = screen.getByRole('region', { name: 'What shoppers read at checkout' })
  expect([...reads.querySelectorAll('.rounded-lg')].map((slip) => slip.textContent)).toEqual([
    'Every orderDeliveryFree',
  ])
})

it('says what every order pays when nothing is delivered free', async () => {
  await show({ feePaise: 4900, freeFromPaise: null, version: 1 })

  expect(
    within(screen.getByRole('region', { name: 'The rule now' }))
      .getAllByRole('listitem')
      .map((tile) => tile.textContent),
  ).toEqual(['Every order₹49'])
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
