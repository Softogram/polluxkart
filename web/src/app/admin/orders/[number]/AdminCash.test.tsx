// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminCash } from './AdminCash'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminCash>['order']

const RECORD = '/api/v1/admin/orders/{number}/cash-collection'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/cash-collection'
const RECORDED = { number: 'PK2612-00042', collectedAt: '2026-12-28T10:00:00Z' }
const DELIVERED: Order = { number: 'PK2612-00042', mayRecordCash: true, totalPaise: 2_999_900 }

const show = (order: Order = DELIVERED) => render(<AdminCash order={order} />)
const button = () => screen.getByRole('button', { name: 'Record the cash' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Record the cash' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

// W6 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md
it('is a real button while the API says the cash may be recorded, and nothing otherwise', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
  cleanup()

  const { container } = show({ ...DELIVERED, mayRecordCash: false })
  expect(container.textContent).toBe('')
})

it('asks first, naming the order and the cash', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', { name: 'Record the cash of order PK2612-00042?' })
  expect(
    within(asked).getByText(
      'Record it once the courier has paid the shop ₹29,999 for this order. It is recorded once, with your name, and stays.',
    ),
  ).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

// W7
it('records it with the key alone, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', RECORD, RECORDED)
  const { rerender } = show()

  await userEvent.click(button())
  await userEvent.click(yes())

  expect(await screen.findByText('The cash is recorded.')).toBeTruthy()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()

  rerender(<AdminCash order={{ ...DELIVERED, mayRecordCash: false }} />)
  expect(screen.getByRole('status').textContent).toBe('The cash is recorded.')
  expect(screen.queryByRole('button', { name: 'Record the cash' })).toBeNull()
  expect(screen.queryByText('Recording the cash needs JavaScript.')).toBeNull()
})

it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', RECORD, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', RECORD, RECORDED)
  await userEvent.click(yes())
  await screen.findByText('The cash is recorded.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

// W8
it.each([
  ['cash_collected_already', 409, 'Somebody recorded the cash of this order already.', true],
  [
    'order_not_delivered',
    409,
    'This order is not delivered, so the courier has no cash of it.',
    true,
  ],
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

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})

it('asks again with a new key after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', RECORD, 'cash_key_reused', 400)
  show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', RECORD, RECORDED)
  await userEvent.click(button())
  await userEvent.click(yes())

  await screen.findByText('The cash is recorded.')
  expect(new Set(api.keys).size).toBe(2)
})

it('changes nothing when the admin goes back', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())
  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))

  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})
