// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminSendBack } from './AdminSendBack'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminSendBack>['order']
type Line = Order['lines'][number]

const SEND_BACK = '/api/v1/admin/orders/{number}/return-to-origin'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/return-to-origin'
const SENT_BACK = { number: 'PK2612-00042', sentBackAt: '2026-12-28T10:00:00Z' }
const NOTE = 'The box of one phone was crushed.'

const line = (name: string, choices: string, quantity: number): Line => ({
  name,
  brand: 'Samsung',
  choices,
  quantity,
  unitPricePaise: 2_999_900,
  amountPaise: 2_999_900 * quantity,
})

/** An order paid online of two phones and one cover, shipped. */
const SHIPPED: Order = {
  number: 'PK2612-00042',
  status: 'SHIPPED',
  allowedMoves: ['DELIVERED', 'RTO'],
  paymentMethod: 'ONLINE',
  refundIfSentBackPaise: 6_049_700,
  lines: [line('Galaxy A56', 'Black', 2), line('Clear cover', '', 1)],
}

const show = (order: Order = SHIPPED) => render(<AdminSendBack order={order} />)
const button = () => screen.getByRole('button', { name: 'Record as come back' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Record as come back' })
const phones = () =>
  dialog().getByRole('textbox', { name: 'Units back on sale, Galaxy A56, Black' })
const covers = () => dialog().getByRole('textbox', { name: 'Units back on sale, Clear cover' })
const note = () => dialog().getByRole('textbox', { name: 'Note for the shop' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

async function type(field: HTMLElement, text: string) {
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}

// W1 of docs/design/test/issue-152-returned-to-origin.md
it('is a real button for a shipped order, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['confirmed', 'CONFIRMED', ['PACKED', 'CANCELLED']],
  ['packed', 'PACKED', ['SHIPPED', 'CANCELLED']],
  ['delivered', 'DELIVERED', []],
  ['come back', 'RTO', []],
  ['cancelled', 'CANCELLED', []],
  // The page decides nothing from rules of its own: only what the API allows now.
  ['shipped, when the API allows no move to RTO', 'SHIPPED', ['DELIVERED']],
  ['not shipped, even when the API would allow it', 'DELIVERED', ['RTO']],
] as const)('shows nothing for an order that is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...SHIPPED, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

// W2
it('asks first, with a field for each line filled with what was sent, and the money that goes back', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', {
    name: 'Did the parcel of order PK2612-00042 come back?',
  })
  expect(
    within(asked).getByText(
      'Do this once the courier has brought the parcel back undelivered, and check every unit first. A unit that fails the check is written off, and never goes back on sale.',
    ),
  ).toBeTruthy()
  expect(
    within(asked).getByText(
      '₹60,497 goes back to the shopper, delivery included, to the account or card that paid it.',
    ),
  ).toBeTruthy()
  expect(
    within(asked).getByText(
      'The invoice is taken back by a credit note, and the shopper gets an email. This cannot be undone.',
    ),
  ).toBeTruthy()
  expect((phones() as HTMLInputElement).value).toBe('2')
  expect((covers() as HTMLInputElement).value).toBe('1')
  expect((note() as HTMLTextAreaElement).value).toBe('')
  expect(within(asked).getByText('Of 2 sent. The others are written off.')).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

it('says that nothing goes back for an order in cash', async () => {
  standInApi()
  show({ ...SHIPPED, paymentMethod: 'CASH_ON_DELIVERY', refundIfSentBackPaise: 0 })

  await userEvent.click(button())

  expect(
    dialog().getByText('It was to be paid in cash on delivery, so nothing goes back.'),
  ).toBeTruthy()
  expect(dialog().queryByText(/goes back to the shopper/)).toBeNull()
})

// W3
it('sends nothing while a unit is written off without a note, or a number does not fit its line', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await type(phones(), '1')
  await userEvent.click(yes())

  expect(dialog().getByText('Please write why units are written off.')).toBeTruthy()
  expect(note().getAttribute('aria-invalid')).toBe('true')
  await type(note(), NOTE)
  expect(dialog().queryByText('Please write why units are written off.')).toBeNull()

  for (const wrong of ['3', '-1', 'one', '', '1.5']) {
    await type(phones(), wrong)
    await userEvent.click(yes())
    expect(dialog().getByText('Give a number from 0 to 2.')).toBeTruthy()
    expect(phones().getAttribute('aria-invalid')).toBe('true')
  }
  await type(phones(), '0')
  expect(dialog().queryByText('Give a number from 0 to 2.')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

// W4
it('records from the status that the page showed, with the units of each line and the note, and says so', async () => {
  const api = standInApi()
  api.answers('post', SEND_BACK, SENT_BACK)
  show()
  await userEvent.click(button())

  await type(phones(), ' 1 ')
  await type(note(), NOTE)
  await userEvent.click(yes())

  expect(await screen.findByText('The parcel is recorded as come back.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The parcel is recorded as come back.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([{ from: 'SHIPPED', unitsBack: [1, 1], note: NOTE }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends no note when every unit came back and none was written', async () => {
  const api = standInApi()
  api.answers('post', SEND_BACK, SENT_BACK)
  show()
  await userEvent.click(button())

  await type(note(), '   ')
  await userEvent.click(yes())

  await screen.findByText('The parcel is recorded as come back.')
  expect(api.sent).toEqual([{ from: 'SHIPPED', unitsBack: [2, 1], note: null }])
})

it('keeps saying so, and offers no second recording, once the page loaded the order that came back', async () => {
  const api = standInApi()
  api.answers('post', SEND_BACK, SENT_BACK)
  const { rerender } = show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByText('The parcel is recorded as come back.')

  rerender(<AdminSendBack order={{ ...SHIPPED, status: 'RTO', allowedMoves: [] }} />)

  expect(screen.getByRole('status').textContent).toBe('The parcel is recorded as come back.')
  expect(screen.queryByRole('button', { name: 'Record as come back' })).toBeNull()
  expect(screen.queryByText('Recording a parcel as come back needs JavaScript.')).toBeNull()
})

// W5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', SEND_BACK, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', SEND_BACK, SENT_BACK)
  await userEvent.click(yes())
  await screen.findByText('The parcel is recorded as come back.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key, and every unit again, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', SEND_BACK, 'move_key_reused', 400)
  show()
  await userEvent.click(button())
  await type(covers(), '0')
  await type(note(), NOTE)
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', SEND_BACK, SENT_BACK)
  await userEvent.click(button())
  expect((covers() as HTMLInputElement).value).toBe('1')
  expect((note() as HTMLTextAreaElement).value).toBe('')
  await userEvent.click(yes())

  await screen.findByText('The parcel is recorded as come back.')
  expect(new Set(api.keys).size).toBe(2)
})

// W6
it.each([
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  ['units_back_invalid', 400, 'Give each line a number of units back on sale', false],
  [
    'write_off_note_needed',
    400,
    'Please say in the note for the shop why units are written off.',
    false,
  ],
  ['order_not_found', 404, 'We could not find this order.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', SEND_BACK, code, status)
  show()
  await userEvent.click(button())

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  // Said once: the dialog is still in the page for a moment, and would say it a second time.
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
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
