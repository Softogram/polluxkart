// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { CashRule } from '@/lib/cash-on-delivery'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { CashForm } from './CashForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const RULE = '/api/v1/admin/checkout/cash-on-delivery'
const NEW_SHOP: CashRule = { mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0, version: 7 }

const MOST = 'Highest total in cash, in rupees'
const ORDERS = 'Orders in cash at once'
const FEE = 'Fee for paying in cash, in rupees'

async function fill(label: string, text: string) {
  const field = screen.getByLabelText(label)
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))
const question = async () => within(await screen.findByRole('alertdialog'))

it('shows the rule that holds, in rupees and orders', () => {
  standInApi()
  render(<CashForm rule={{ ...NEW_SHOP, feePaise: 4950 }} />)

  expect(screen.getByLabelText<HTMLInputElement>(MOST).value).toBe('50000')
  expect(screen.getByLabelText<HTMLInputElement>(ORDERS).value).toBe('2')
  expect(screen.getByLabelText<HTMLInputElement>(FEE).value).toBe('49.50')
})

it('asks three questions, each in a numbered box with its own field, and then "Save"', () => {
  standInApi()
  render(<CashForm rule={NEW_SHOP} />)

  const form = screen.getByRole('form', { name: 'Change the rule' })
  const questions = within(form).getAllByRole('region')
  expect(questions.map((box) => box.getAttribute('aria-label'))).toEqual([
    'How much may one order cost in cash?',
    'How many at once, for one shopper?',
    'Does paying in cash cost more?',
  ])
  expect(questions.map((box) => box.querySelector('[aria-hidden]')?.textContent)).toEqual([
    '1',
    '2',
    '3',
  ])
  expect(within(questions[0]!).getByLabelText(MOST)).toBeTruthy()
  expect(within(questions[1]!).getByLabelText(ORDERS)).toBeTruthy()
  expect(within(questions[2]!).getByLabelText(FEE)).toBeTruthy()
  expect(
    within(form).getByText('You see the old and the new rule once more before it counts.'),
  ).toBeTruthy()
})

it('asks first with both rules in words, then saves with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', RULE, undefined)
  render(<CashForm rule={NEW_SHOP} />)

  await fill(MOST, '25,000')
  await fill(ORDERS, '1')
  await fill(FEE, '49')
  await save()
  const asked = await question()
  expect(asked.getByRole('heading').textContent).toBe('Change the rule of Cash on Delivery?')
  expect(screen.getByRole('alertdialog').textContent).toContain(
    'Now: Orders of up to ₹50,000 may be paid in cash. A shopper may have 2 orders on their way at once that they pay in cash. Paying in cash costs nothing more.' +
      'After saving: Orders of up to ₹25,000 may be paid in cash. A shopper may have 1 order on its way at a time that they pay in cash. Paying in cash adds ₹49 to an order.' +
      'Every checkout shows it at once.',
  )
  expect(puts(api.calls)).toEqual([])
  await userEvent.click(asked.getByRole('button', { name: 'Save it' }))

  expect(
    (
      await screen.findByText(/^Saved\. Orders of up to ₹25,000 may be paid in cash\./)
    ).getAttribute('role'),
  ).toBe('status')
  expect(puts(api.calls)).toEqual([`PUT ${RULE}?version=7`])
  expect(api.sent).toEqual([{ mostTotalPaise: 2500000, openOrdersMost: 1, feePaise: 4900 }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends nothing when the admin goes back', async () => {
  const api = standInApi()
  render(<CashForm rule={NEW_SHOP} />)

  await fill(FEE, '49')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Go back' }))

  expect(puts(api.calls)).toEqual([])
  expect(screen.getByLabelText<HTMLInputElement>(FEE).value).toBe('49')
})

it('saves without asking when nothing changed', async () => {
  const api = standInApi()
  api.answers('put', RULE, undefined)
  render(<CashForm rule={NEW_SHOP} />)

  await save()

  await screen.findByText(/^Saved\./)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(api.sent).toEqual([{ mostTotalPaise: 5000000, openOrdersMost: 2, feePaise: 0 }])
})

it.each([
  [MOST, ''],
  [MOST, 'fifty thousand'],
  [MOST, '-1'],
  [ORDERS, ''],
  [ORDERS, '1.5'],
  [ORDERS, 'two'],
  [FEE, ''],
  [FEE, '49.505'],
])('refuses %s "%s" before it asks anything', async (label, text) => {
  const api = standInApi()
  render(<CashForm rule={NEW_SHOP} />)

  await fill(label, text)
  await save()

  expect(screen.getByLabelText(label).getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(screen.getByLabelText(label))
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(puts(api.calls)).toEqual([])
})

it('says why the shop refused limits that reach the law, and keeps what was typed', async () => {
  const api = standInApi()
  api.refuses('put', RULE, 'cash_limits_too_high', 400)
  render(<CashForm rule={NEW_SHOP} />)

  await fill(ORDERS, '4')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Save it' }))

  expect((await screen.findByRole('alert')).textContent).toBe(
    'With these limits, one shopper could owe two lakh rupees or more in cash at once, which the law does not allow. Please lower the highest total or the number of orders.',
  )
  expect(screen.getByLabelText<HTMLInputElement>(ORDERS).value).toBe('4')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', RULE, 'concurrent_update', 409)
  render(<CashForm rule={NEW_SHOP} />)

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
    { field: 'openOrdersMost', code: 'out_of_range' },
  ])
  render(<CashForm rule={NEW_SHOP} />)

  await fill(ORDERS, '11')
  await fill(MOST, '100')
  await save()
  await userEvent.click((await question()).getByRole('button', { name: 'Save it' }))

  await vi.waitFor(() =>
    expect(screen.getByLabelText(ORDERS).getAttribute('aria-invalid')).toBe('true'),
  )
  expect(screen.getByLabelText(MOST).getAttribute('aria-invalid')).not.toBe('true')
  expect(refresh).not.toHaveBeenCalled()
})
