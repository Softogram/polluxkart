// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminCashPayback } from './AdminCashPayback'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminCashPayback>['order']

const RECORD = '/api/v1/admin/orders/{number}/cash-payback'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/cash-payback'
const RECORDED = { number: 'PK2612-00042', paidBackAt: '2026-12-29T10:00:00Z' }
const OWED: Order = { number: 'PK2612-00042', mayRecordPayback: true, totalPaise: 2_999_900 }

const show = (order: Order = OWED) => render(<AdminCashPayback order={order} />)
const button = () => screen.getByRole('button', { name: 'Record the cash paid back' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Record the cash paid back' })
const field = (label: string) => dialog().getByLabelText<HTMLInputElement>(label)
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

/** The dialog filled in for a payback by UPI, as the bank's receipt says it. */
async function byUpi(amount = '29999', upiId = 'priya.s@okaxis') {
  await userEvent.type(field('Amount sent, in rupees'), amount)
  await userEvent.selectOptions(field('How it was sent'), 'UPI')
  await userEvent.type(field('UPI ID'), upiId)
  await userEvent.type(field("The bank's reference"), '412345678901')
}

// W1 of docs/design/test/issue-402-cash-paid-back.md
it('is a real button while the API says the cash is owed, and nothing otherwise', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
  cleanup()

  const { container } = show({ ...OWED, mayRecordPayback: false })
  expect(container.textContent).toBe('')
})

// W2
it('asks first, naming the order, the cash owed and what to do before, with every field empty', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', {
    name: 'Record the cash paid back for order PK2612-00042?',
  })
  expect(
    within(asked).getByText(
      "Send ₹29,999 from the shop's bank first, to the UPI ID or bank account that the shopper gave by phone or email, after checking it with them. Then record it here, once.",
    ),
  ).toBeTruthy()
  expect(within(asked).getByText(/never the UPI ID or the account/)).toBeTruthy()
  expect(field('Amount sent, in rupees').value).toBe('')
  expect(field('How it was sent').value).toBe('')
  expect(field("The bank's reference").value).toBe('')
  expect(dialog().queryByLabelText('UPI ID')).toBeNull()
  expect(dialog().queryByLabelText('Account number')).toBeNull()

  await userEvent.selectOptions(field('How it was sent'), 'UPI')
  expect(field('UPI ID').value).toBe('')
  expect(dialog().queryByLabelText('IFSC')).toBeNull()

  await userEvent.selectOptions(field('How it was sent'), 'BANK_TRANSFER')
  expect(field('Account number').value).toBe('')
  expect(field('IFSC').value).toBe('')
  expect(dialog().queryByLabelText('UPI ID')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

// W3
it('sends nothing until each field is right, says which is not, and drops the message once it is', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())

  expect(dialog().getByText('Give the amount in rupees, such as 29999.')).toBeTruthy()
  expect(dialog().getByText('Please choose how it was sent.')).toBeTruthy()
  expect(dialog().getByText(/^Give the bank's reference/)).toBeTruthy()
  expect(field('Amount sent, in rupees').getAttribute('aria-invalid')).toBe('true')

  await userEvent.type(field('Amount sent, in rupees'), '2999')
  await userEvent.selectOptions(field('How it was sent'), 'UPI')
  await userEvent.type(field('UPI ID'), 'priya.s')
  await userEvent.type(field("The bank's reference"), '4123-4567-8901')
  await userEvent.click(yes())

  expect(
    dialog().getByText(
      "This order owes ₹29,999. Pay back the whole amount, and type what the bank's receipt says.",
    ),
  ).toBeTruthy()
  expect(dialog().queryByText('Please choose how it was sent.')).toBeNull()
  expect(dialog().getByText('Give the UPI ID, such as name@bank.')).toBeTruthy()
  expect(dialog().getByText(/^Give the bank's reference/)).toBeTruthy()

  await userEvent.type(field('Amount sent, in rupees'), '.505')
  expect(dialog().queryByText(/^This order owes/)).toBeTruthy()
  await userEvent.click(yes())
  expect(dialog().getByText('Give the amount in rupees, such as 29999.')).toBeTruthy()

  await userEvent.clear(field('UPI ID'))
  await userEvent.type(field('UPI ID'), 'priya.s@okaxis')
  expect(dialog().queryByText('Give the UPI ID, such as name@bank.')).toBeNull()

  await userEvent.selectOptions(field('How it was sent'), 'BANK_TRANSFER')
  await userEvent.type(field('Account number'), '12345678')
  await userEvent.type(field('IFSC'), 'SBIN1001234')
  await userEvent.click(yes())

  expect(dialog().getByText('Give the account number: 9 to 18 digits.')).toBeTruthy()
  expect(
    dialog().getByText('Give the IFSC: 11 letters and digits, such as SBIN0001234.'),
  ).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

// W4
it('records a payback by UPI with the key and the fields of UPI alone, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', RECORD, RECORDED)
  const { rerender } = show()
  await userEvent.click(button())

  await byUpi('29,999.00', '  priya.s@okaxis ')
  await userEvent.click(yes())

  expect(await screen.findByText('The cash paid back is recorded.')).toBeTruthy()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([
    { amountPaise: 2_999_900, way: 'UPI', upiId: 'priya.s@okaxis', reference: '412345678901' },
  ])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()

  rerender(<AdminCashPayback order={{ ...OWED, mayRecordPayback: false }} />)
  expect(screen.getByRole('status').textContent).toBe('The cash paid back is recorded.')
  expect(screen.queryByRole('button', { name: 'Record the cash paid back' })).toBeNull()
  expect(screen.queryByText('Recording the cash paid back needs JavaScript.')).toBeNull()
})

it('records a bank transfer with its account and IFSC, and never a UPI ID typed before', async () => {
  const api = standInApi()
  api.answers('post', RECORD, RECORDED)
  show()
  await userEvent.click(button())

  await byUpi()
  await userEvent.selectOptions(field('How it was sent'), 'BANK_TRANSFER')
  await userEvent.type(field('Account number'), ' 123456789012')
  await userEvent.type(field('IFSC'), 'sbin0001234 ')
  await userEvent.clear(field("The bank's reference"))
  await userEvent.type(field("The bank's reference"), 'SBIN526363123456')
  await userEvent.click(yes())

  await screen.findByText('The cash paid back is recorded.')
  expect(api.sent).toEqual([
    {
      amountPaise: 2_999_900,
      way: 'BANK_TRANSFER',
      accountNumber: '123456789012',
      ifsc: 'sbin0001234',
      reference: 'SBIN526363123456',
    },
  ])
})

// W5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', RECORD, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())
  await byUpi()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', RECORD, RECORDED)
  await userEvent.click(yes())
  await screen.findByText('The cash paid back is recorded.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key, and empty fields, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', RECORD, 'payback_key_reused', 400)
  show()
  await userEvent.click(button())
  await byUpi()
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', RECORD, RECORDED)
  await userEvent.click(button())
  expect(field('Amount sent, in rupees').value).toBe('')
  await byUpi()
  await userEvent.click(yes())

  await screen.findByText('The cash paid back is recorded.')
  expect(new Set(api.keys).size).toBe(2)
})

// W6
it.each([
  [
    'cash_paid_back_already',
    409,
    'Somebody recorded the cash paid back of this order already.',
    true,
  ],
  ['cash_not_owed', 409, 'The shop owes no cash of this order now.', true],
  [
    'not_paid_in_cash',
    409,
    'This order is paid online, so there is no cash of it to record.',
    true,
  ],
  ['order_not_found', 404, 'We could not find this order.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', RECORD, code, status)
  show()
  await userEvent.click(button())
  await byUpi()

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})

it('keeps the dialog open after a wrong amount, so the admin corrects it and sends it with the same key', async () => {
  const api = standInApi()
  api.refuses('post', RECORD, 'payback_amount_wrong', 400)
  show()
  await userEvent.click(button())
  await byUpi()

  await userEvent.click(yes())

  expect((await dialog().findByRole('alert')).textContent).toContain(
    'The cash paid back is the whole total of the order.',
  )
  expect(refresh).not.toHaveBeenCalled()
  api.answers('post', RECORD, RECORDED)
  await userEvent.click(yes())

  await screen.findByText('The cash paid back is recorded.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('changes nothing when the admin goes back', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())
  await byUpi()
  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))

  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})
