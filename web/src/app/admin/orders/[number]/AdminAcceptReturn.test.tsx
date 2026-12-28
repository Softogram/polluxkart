// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminAcceptReturn } from './AdminAcceptReturn'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminAcceptReturn>['order']
type Line = Order['lines'][number]

const ACCEPT = '/api/v1/admin/orders/{number}/return-accept'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/return-accept'
const ACCEPTED = { number: 'PK2612-00042', returnedAt: '2026-12-28T10:00:00Z' }
const NOTE = 'The screen of one phone is cracked.'

const line = (name: string, choices: string, quantity: number): Line => ({
  name,
  brand: 'Samsung',
  choices,
  quantity,
  unitPricePaise: 2_999_900,
  amountPaise: 2_999_900 * quantity,
})

/** An order paid online of two phones and one cover, delivered, whose shopper asked to return it. */
const ASKED: Order = {
  number: 'PK2612-00042',
  status: 'RETURN_REQUESTED',
  allowedMoves: ['RETURNED', 'DELIVERED'],
  paymentMethod: 'ONLINE',
  refundIfReturnedPaise: 6_049_700,
  lines: [line('Galaxy A56', 'Black', 2), line('Clear cover', '', 1)],
  returnAsked: { reason: 'DAMAGED', askedAt: '2026-12-24T05:00:00Z' },
  mayRecordCash: false,
}

/** The same in cash, its cash recorded. */
const IN_CASH: Order = { ...ASKED, paymentMethod: 'CASH_ON_DELIVERY' }

const show = (order: Order = ASKED) => render(<AdminAcceptReturn order={order} />)
const button = () => screen.getByRole('button', { name: 'Accept the return' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Accept the return' })
const phones = () =>
  dialog().getByRole('textbox', { name: 'Units back on sale, Galaxy A56, Black' })
const covers = () => dialog().getByRole('textbox', { name: 'Units back on sale, Clear cover' })
const note = () => dialog().getByRole('textbox', { name: 'Note for the shop' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)
const FIRST = 'A return of an order paid in cash is accepted once its cash is recorded.'

async function type(field: HTMLElement, text: string) {
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}

async function allBack() {
  await type(phones(), '2')
  await type(covers(), '1')
}

// W1 of docs/design/test/issue-401-accept-returns.md
it('is a real button for an order that waits for its return, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
  expect(screen.queryByText(FIRST)).toBeNull()
})

it.each([
  ['delivered', 'DELIVERED', ['RETURN_REQUESTED']],
  ['returned', 'RETURNED', []],
  ['come back', 'RTO', []],
  ['cancelled', 'CANCELLED', []],
  // The page decides nothing from rules of its own: only what the API allows now.
  [
    'waiting for its return, when the API allows no move to RETURNED',
    'RETURN_REQUESTED',
    ['DELIVERED'],
  ],
  ['not waiting for its return, even when the API would allow it', 'DELIVERED', ['RETURNED']],
] as const)('shows nothing for an order that is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...ASKED, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

// W2
it('asks first, with why the shopper asked, an empty field for each line, and the money that goes back', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', {
    name: 'Accept the return of order PK2612-00042?',
  })
  expect(
    within(asked).getByText(
      'Do this once the item is back with the shop, and check every unit first. A unit that fails the check is written off, and never goes back on sale.',
    ),
  ).toBeTruthy()
  expect(within(asked).getByText('Why the shopper asked: It arrived damaged.')).toBeTruthy()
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
  // Empty, so that the admin types what they found rather than confirm what was sent.
  expect((phones() as HTMLInputElement).value).toBe('')
  expect((covers() as HTMLInputElement).value).toBe('')
  expect((note() as HTMLTextAreaElement).value).toBe('')
  // As many characters as the API keeps of a note.
  expect(note().getAttribute('maxlength')).toBe('500')
  expect(within(asked).getByText('Of 2 ordered. The others are written off.')).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

it('says that the shop owes the cash of an order in cash', async () => {
  standInApi()
  show(IN_CASH)

  await userEvent.click(button())

  expect(
    dialog().getByText(
      "₹60,497 was paid in cash. The shop owes it back, and pays it to the shopper's UPI ID or bank account.",
    ),
  ).toBeTruthy()
  expect(dialog().queryByText(/account or card/)).toBeNull()
})

it('says that nothing goes back of an order paid online when Razorpay took nothing', async () => {
  standInApi()
  show({ ...ASKED, refundIfReturnedPaise: 0 })

  await userEvent.click(button())

  expect(dialog().getByText('Razorpay took no money for it, so nothing goes back.')).toBeTruthy()
})

// W3
it('sends nothing while a field is empty, a number does not fit its line, or a unit is written off without a note', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())
  expect(dialog().getByText('Give a number from 0 to 2.')).toBeTruthy()
  expect(dialog().getByText('Give a number from 0 to 1.')).toBeTruthy()
  expect(phones().getAttribute('aria-invalid')).toBe('true')

  await type(covers(), '1')
  expect(dialog().queryByText('Give a number from 0 to 1.')).toBeNull()
  for (const wrong of ['3', '-1', 'one', '', '1.5']) {
    await type(phones(), wrong)
    await userEvent.click(yes())
    expect(dialog().getByText('Give a number from 0 to 2.')).toBeTruthy()
    expect(phones().getAttribute('aria-invalid')).toBe('true')
  }

  await type(phones(), '1')
  await userEvent.click(yes())
  expect(dialog().queryByText('Give a number from 0 to 2.')).toBeNull()
  expect(dialog().getByText('Please write why units are written off.')).toBeTruthy()
  expect(note().getAttribute('aria-invalid')).toBe('true')
  // A note of spaces alone says nothing.
  await type(note(), '   ')
  await userEvent.click(yes())
  expect(dialog().getByText('Please write why units are written off.')).toBeTruthy()
  await type(note(), NOTE)
  expect(dialog().queryByText('Please write why units are written off.')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

// W4
it('accepts from the status that the page showed, with the units of each line and the note, and says so', async () => {
  const api = standInApi()
  api.answers('post', ACCEPT, ACCEPTED)
  show()
  await userEvent.click(button())

  await type(phones(), ' 1 ')
  await type(covers(), '1')
  await type(note(), NOTE)
  await userEvent.click(yes())

  expect(await screen.findByText('The return is accepted.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The return is accepted.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([{ from: 'RETURN_REQUESTED', unitsBack: [1, 1], note: NOTE }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends no note when every unit came back and none was written', async () => {
  const api = standInApi()
  api.answers('post', ACCEPT, ACCEPTED)
  show()
  await userEvent.click(button())

  await allBack()
  await type(note(), '   ')
  await userEvent.click(yes())

  await screen.findByText('The return is accepted.')
  expect(api.sent).toEqual([{ from: 'RETURN_REQUESTED', unitsBack: [2, 1], note: null }])
})

it('keeps saying so, and offers no second acceptance, once the page loaded the returned order', async () => {
  const api = standInApi()
  api.answers('post', ACCEPT, ACCEPTED)
  const { rerender } = show()
  await userEvent.click(button())
  await allBack()
  await userEvent.click(yes())
  await screen.findByText('The return is accepted.')

  rerender(<AdminAcceptReturn order={{ ...ASKED, status: 'RETURNED', allowedMoves: [] }} />)

  expect(screen.getByRole('status').textContent).toBe('The return is accepted.')
  expect(screen.queryByRole('button', { name: 'Accept the return' })).toBeNull()
  expect(screen.queryByText('Accepting a return needs JavaScript.')).toBeNull()
})

// W5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', ACCEPT, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())
  await allBack()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', ACCEPT, ACCEPTED)
  await userEvent.click(yes())
  await screen.findByText('The return is accepted.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key, and empty fields again, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', ACCEPT, 'move_key_reused', 400)
  show()
  await userEvent.click(button())
  await type(phones(), '2')
  await type(covers(), '0')
  await type(note(), NOTE)
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', ACCEPT, ACCEPTED)
  await userEvent.click(button())
  expect((phones() as HTMLInputElement).value).toBe('')
  expect((covers() as HTMLInputElement).value).toBe('')
  expect((note() as HTMLTextAreaElement).value).toBe('')
  await allBack()
  await userEvent.click(yes())

  await screen.findByText('The return is accepted.')
  expect(new Set(api.keys).size).toBe(2)
})

// W6
it.each([
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  [
    'cash_not_recorded',
    409,
    'Record the cash of this order first: a return of an order paid in cash is accepted once its cash is recorded.',
    true,
  ],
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
  api.refuses('post', ACCEPT, code, status)
  show()
  await userEvent.click(button())
  await allBack()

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

// W7
it('offers no acceptance of an order in cash whose cash may still be recorded, and says to record it first', () => {
  standInApi()
  show({
    ...IN_CASH,
    allowedMoves: ['DELIVERED'],
    refundIfReturnedPaise: null,
    mayRecordCash: true,
  })

  expect(screen.queryByRole('button', { name: 'Accept the return' })).toBeNull()
  expect(screen.getByText(FIRST)).toBeTruthy()
  expect(screen.queryByText('Accepting a return needs JavaScript.')).toBeNull()
})

it('says nothing of the cash once the order no longer waits for its return', () => {
  standInApi()
  const { container } = show({
    ...IN_CASH,
    status: 'DELIVERED',
    allowedMoves: ['RETURN_REQUESTED'],
    mayRecordCash: true,
  })

  expect(container.textContent).toBe('')
})
