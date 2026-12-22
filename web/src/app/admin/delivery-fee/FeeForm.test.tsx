// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { DeliveryFee } from '@/lib/delivery-fee'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { FeeForm } from './FeeForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const RULE = '/api/v1/admin/checkout/delivery-fee'
const FREE: DeliveryFee = { feePaise: 0, freeFromPaise: null, version: 7 }
const SMALL_ORDERS_PAY: DeliveryFee = { feePaise: 4900, freeFromPaise: 50000, version: 8 }

const FEE = 'Delivery fee in rupees'
const FROM = 'Free delivery from, in rupees (optional)'

async function fill(label: string, text: string) {
  const field = screen.getByLabelText(label)
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))
const question = async () => within(await screen.findByRole('alertdialog'))

it('shows the amounts of the rule that holds, in rupees', () => {
  standInApi()
  render(<FeeForm rule={SMALL_ORDERS_PAY} />)

  expect(screen.getByLabelText<HTMLInputElement>(FEE).value).toBe('49')
  expect(screen.getByLabelText<HTMLInputElement>(FROM).value).toBe('500')
})

it('shows an empty "free from" when there is none', () => {
  standInApi()
  render(<FeeForm rule={FREE} />)

  expect(screen.getByLabelText<HTMLInputElement>(FEE).value).toBe('0')
  expect(screen.getByLabelText<HTMLInputElement>(FROM).value).toBe('')
})

it('asks first with both rules in words, then saves with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', RULE, undefined)
  render(<FeeForm rule={FREE} />)

  await fill(FEE, '49')
  await fill(FROM, '500')
  await save()
  const asked = await question()
  expect(asked.getByRole('heading').textContent).toBe('Change the delivery fee?')
  expect(screen.getByRole('alertdialog').textContent).toContain(
    'Now: Delivery is free for every order.' +
      'After saving: Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free.' +
      'Every checkout shows it at once.',
  )
  expect(puts(api.calls)).toEqual([])
  await userEvent.click(asked.getByRole('button', { name: 'Save it' }))

  expect(
    (
      await screen.findByText(
        'Saved. Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free.',
      )
    ).getAttribute('role'),
  ).toBe('status')
  expect(puts(api.calls)).toEqual([`PUT ${RULE}?version=7`])
  expect(api.sent).toEqual([{ feePaise: 4900, freeFromPaise: 50000 }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends nothing when the admin goes back', async () => {
  const api = standInApi()
  render(<FeeForm rule={FREE} />)

  await fill(FEE, '49')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Go back' }))

  expect(puts(api.calls)).toEqual([])
  expect(screen.getByLabelText<HTMLInputElement>(FEE).value).toBe('49')
  expect(screen.getByRole('status').textContent).toBe('')
})

it('sends null for an empty "free from", so that every order pays the fee', async () => {
  const api = standInApi()
  api.answers('put', RULE, undefined)
  render(<FeeForm rule={SMALL_ORDERS_PAY} />)

  await fill(FROM, '')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Save it' }))

  await screen.findByText('Saved. Every order pays ₹49 for delivery.')
  expect(api.sent).toEqual([{ feePaise: 4900, freeFromPaise: null }])
})

it('takes rupees with paise and commas, and sends whole paise', async () => {
  const api = standInApi()
  api.answers('put', RULE, undefined)
  render(<FeeForm rule={FREE} />)

  await fill(FEE, '49.50')
  await fill(FROM, '1,50,000')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Save it' }))

  await screen.findByText(/^Saved\./)
  expect(api.sent).toEqual([{ feePaise: 4950, freeFromPaise: 15000000 }])
})

it('saves without asking when nothing changed', async () => {
  const api = standInApi()
  api.answers('put', RULE, undefined)
  render(<FeeForm rule={SMALL_ORDERS_PAY} />)

  await save()

  await screen.findByText(/^Saved\./)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(api.sent).toEqual([{ feePaise: 4900, freeFromPaise: 50000 }])
})

it.each([
  [FEE, ''],
  [FEE, '-1'],
  [FEE, 'forty'],
  [FEE, '49.505'],
  [FROM, 'free'],
])('refuses %s "%s" before it asks anything', async (label, text) => {
  const api = standInApi()
  render(<FeeForm rule={SMALL_ORDERS_PAY} />)

  await fill(label, text)
  await save()

  expect(screen.getByLabelText(label).getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(screen.getByLabelText(label))
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(puts(api.calls)).toEqual([])
})

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', RULE, 'concurrent_update', 409)
  render(<FeeForm rule={FREE} />)

  await fill(FEE, '49')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Save it' }))

  expect(await screen.findByText(/Somebody changed this at the same time/)).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>(FEE).value).toBe('49')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('shows the mistake that the shop found under its field', async () => {
  const api = standInApi()
  api.refuses('put', RULE, 'validation_failed', 400, [
    { field: 'freeFromPaise', code: 'out_of_range' },
  ])
  render(<FeeForm rule={FREE} />)

  await fill(FEE, '49')
  await fill(FROM, '0')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Save it' }))

  await vi.waitFor(() =>
    expect(screen.getByLabelText(FROM).getAttribute('aria-invalid')).toBe('true'),
  )
  expect(screen.getByLabelText(FEE).getAttribute('aria-invalid')).not.toBe('true')
  expect(refresh).not.toHaveBeenCalled()
})
