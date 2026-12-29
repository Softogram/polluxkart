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

const REPLACE = '/api/v1/admin/orders/{number}/return-replacement'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/return-replacement'
const REPLACED = { number: 'PK2612-00042', acceptedAt: '2026-12-29T10:00:00Z' }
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
  allowedMoves: ['RETURNED', 'REPLACEMENT_DUE', 'DELIVERED'],
  paymentMethod: 'ONLINE',
  refundIfReturnedPaise: 6_049_700,
  lines: [line('Galaxy A56', 'Black', 2), line('Clear cover', '', 1)],
  returnAsked: { reason: 'DAMAGED', askedAt: '2026-12-24T05:00:00Z' },
  mayRecordCash: false,
}

const show = (order: Order = ASKED) => render(<AdminAcceptReturn order={order} replacement />)
const button = () => screen.getByRole('button', { name: 'Send a replacement' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Send a replacement' })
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

// W1 of docs/design/test/issue-403-replacement.md
it('is a real button beside the acceptance, for an order that waits for its return, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
  // The line about the cash stands once, beside "Accept the return".
  expect(screen.queryByText(FIRST)).toBeNull()
  expect(screen.queryByRole('button', { name: 'Accept the return' })).toBeNull()
})

it.each([
  ['delivered', 'DELIVERED', ['RETURN_REQUESTED']],
  ['returned', 'RETURNED', []],
  ['waiting for its replacement', 'REPLACEMENT_DUE', []],
  ['cancelled', 'CANCELLED', []],
  // The page decides nothing from rules of its own: only what the API allows now.
  [
    'waiting for its return, when the API allows no move to REPLACEMENT_DUE',
    'RETURN_REQUESTED',
    ['RETURNED', 'DELIVERED'],
  ],
  [
    'not waiting for its return, even when the API would allow it',
    'DELIVERED',
    ['REPLACEMENT_DUE'],
  ],
] as const)('shows nothing for an order that is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...ASKED, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

it('shows nothing, and never the line about the cash, for an order in cash whose cash may still be recorded', () => {
  standInApi()
  const { container } = show({
    ...ASKED,
    paymentMethod: 'CASH_ON_DELIVERY',
    allowedMoves: ['DELIVERED'],
    refundIfReturnedPaise: null,
    mayRecordCash: true,
  })

  expect(container.textContent).toBe('')
})

// W2
it('asks first, with why the shopper asked, an empty field for each line, and that nothing goes back', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', {
    name: 'Send a replacement for order PK2612-00042?',
  })
  expect(
    within(asked).getByText(
      'Do this once the item is back with the shop, and check every unit first. A unit that fails the check is written off, and never goes back on sale.',
    ),
  ).toBeTruthy()
  expect(within(asked).getByText('Why the shopper asked: It arrived damaged.')).toBeTruthy()
  expect(
    within(asked).getByText(
      'The shopper chose a replacement of the same item, at no charge. One more of each line is held in stock for it now, and it waits to be shipped.',
    ),
  ).toBeTruthy()
  expect(
    within(asked).getByText(
      'The payment and the invoice stay as they are: nothing goes back, and no credit note is issued. The shopper gets an email. This cannot be undone.',
    ),
  ).toBeTruthy()
  // Nothing of a refund or a credit note, which a replacement never makes.
  expect(asked.textContent).not.toContain('₹')
  expect(asked.textContent).not.toContain('taken back by a credit note')
  expect((phones() as HTMLInputElement).value).toBe('')
  expect((covers() as HTMLInputElement).value).toBe('')
  expect((note() as HTMLTextAreaElement).value).toBe('')
  expect(note().getAttribute('maxlength')).toBe('500')
  expect(presses(api.calls)).toEqual([])
})

// W3
it('sends nothing while a field is empty, a number does not fit its line, or a unit is written off without a note', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())
  expect(dialog().getAllByText('Give a number from 0 to 2.')).toHaveLength(1)
  expect(dialog().getAllByText('Give a number from 0 to 1.')).toHaveLength(1)

  await type(phones(), '3')
  await type(covers(), '1')
  await userEvent.click(yes())
  expect(dialog().getByText('Give a number from 0 to 2.')).toBeTruthy()

  await type(phones(), '1')
  await userEvent.click(yes())
  expect(dialog().getByText('Please write why units are written off.')).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

// W4
it('sends a replacement from the status that the page showed, with the units of each line and the note, and says so', async () => {
  const api = standInApi()
  api.answers('post', REPLACE, REPLACED)
  show()
  await userEvent.click(button())

  await type(phones(), ' 1 ')
  await type(covers(), '1')
  await type(note(), NOTE)
  await userEvent.click(yes())

  expect(await screen.findByText('The return is accepted with a replacement.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The return is accepted with a replacement.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  // Never the acceptance with a refund.
  expect(api.calls.filter((call) => call.endsWith('/return-accept'))).toEqual([])
  expect(api.sent).toEqual([{ from: 'RETURN_REQUESTED', unitsBack: [1, 1], note: NOTE }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends no note when every unit came back and none was written', async () => {
  const api = standInApi()
  api.answers('post', REPLACE, REPLACED)
  show()
  await userEvent.click(button())

  await allBack()
  await userEvent.click(yes())

  expect(await screen.findByText('The return is accepted with a replacement.')).toBeTruthy()
  expect(api.sent).toEqual([{ from: 'RETURN_REQUESTED', unitsBack: [2, 1], note: null }])
})

it('keeps saying so, and offers no second replacement, once the page loaded the order waiting for it', async () => {
  const api = standInApi()
  api.answers('post', REPLACE, REPLACED)
  const { rerender } = show()
  await userEvent.click(button())
  await allBack()
  await userEvent.click(yes())
  await screen.findByText('The return is accepted with a replacement.')

  rerender(
    <AdminAcceptReturn
      order={{ ...ASKED, status: 'REPLACEMENT_DUE', allowedMoves: [] }}
      replacement
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('The return is accepted with a replacement.')
  expect(screen.queryByRole('button', { name: 'Send a replacement' })).toBeNull()
})

// W5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', REPLACE, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())
  await allBack()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', REPLACE, REPLACED)
  await userEvent.click(yes())
  await screen.findByText('The return is accepted with a replacement.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key, and empty fields again, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', REPLACE, 'move_key_reused', 400)
  show()
  await userEvent.click(button())
  await allBack()
  await userEvent.click(yes())
  await screen.findByRole('alert')

  await userEvent.click(button())
  expect((phones() as HTMLInputElement).value).toBe('')
  expect((covers() as HTMLInputElement).value).toBe('')
  api.answers('post', REPLACE, REPLACED)
  await allBack()
  await userEvent.click(yes())

  expect(await screen.findByText('The return is accepted with a replacement.')).toBeTruthy()
  expect(api.keys).toHaveLength(2)
  expect(api.keys[1]).not.toBe(api.keys[0])
})

// W6
it.each([
  [
    'replacement_out_of_stock',
    409,
    'The shop has too few in stock to send a replacement now. The shopper can have a refund instead.',
    false,
  ],
  [
    'replacement_in_progress',
    409,
    'Somebody is accepting a replacement of this order just now. Please look at the order again.',
    true,
  ],
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  [
    'cash_not_recorded',
    409,
    'Record the cash of this order first: a return of an order paid in cash is accepted once its cash is recorded.',
    true,
  ],
  ['units_back_invalid', 400, 'Give each line a number of units back on sale', false],
  ['order_not_found', 404, 'We could not find this order.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', REPLACE, code, status)
  show()
  await userEvent.click(button())
  await allBack()

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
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
  expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})
