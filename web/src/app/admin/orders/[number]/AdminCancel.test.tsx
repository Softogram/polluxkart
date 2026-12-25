// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminCancel } from './AdminCancel'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminCancel>['order']

const CANCEL = '/api/v1/admin/orders/{number}/cancellation'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/cancellation'
const CANCELLED = { number: 'PK2612-00042', cancelledAt: '2026-12-25T10:00:00Z' }
const PAID: Order = {
  number: 'PK2612-00042',
  status: 'CONFIRMED',
  paymentMethod: 'ONLINE',
  allowedMoves: ['PACKED', 'CANCELLED'],
  refundIfCancelledPaise: 2_999_900,
}
const PACKED_IN_CASH: Order = {
  ...PAID,
  status: 'PACKED',
  paymentMethod: 'CASH_ON_DELIVERY',
  allowedMoves: ['SHIPPED', 'CANCELLED'],
  refundIfCancelledPaise: 0,
}

const show = (order: Order = PAID) => render(<AdminCancel order={order} />)
const button = () => screen.getByRole('button', { name: 'Cancel this order' })
const dialog = () => within(screen.getByRole('alertdialog'))
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

async function filledIn(reason = 'Out of stock, or damaged', note = 'The box came crushed.') {
  await userEvent.click(button())
  await userEvent.selectOptions(dialog().getByRole('combobox', { name: 'Why' }), reason)
  await userEvent.type(dialog().getByRole('textbox', { name: 'Note for the shop' }), note)
}

const yes = () => dialog().getByRole('button', { name: 'Cancel the order' })

// W1
it('is a real button for an order that an admin may cancel, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['shipped', ['DELIVERED', 'RTO']],
  ['waiting for its payment', []],
  ['cancelled', []],
] as const)('shows nothing for an order that is %s', (_, allowedMoves) => {
  standInApi()
  const { container } = show({
    ...PAID,
    allowedMoves: [...allowedMoves],
    refundIfCancelledPaise: null,
  })

  expect(container.textContent).toBe('')
})

// W2
it.each([
  ['paid online', PAID, '₹29,999 goes back to the shopper, to the account or card that paid it.'],
  ['in cash', PACKED_IN_CASH, 'It was to be paid in cash on delivery, so nothing goes back.'],
])('asks first, naming the order and the money of an order %s', async (_, order, money) => {
  const api = standInApi()
  show(order)

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', { name: 'Cancel order PK2612-00042?' })
  expect(
    within(asked).getByText('It will not be packed or sent, and a cancel cannot be undone.'),
  ).toBeTruthy()
  expect(within(asked).getByText(money)).toBeTruthy()
  expect(within(asked).getByText('The shopper is told this in an email.')).toBeTruthy()
  expect(within(asked).getByText('The shopper never sees it.')).toBeTruthy()
  expect(
    within(asked)
      .getAllByRole('option')
      .map((option) => option.textContent),
  ).toEqual([
    'Choose why',
    'Out of stock, or damaged',
    'The shopper asked for it',
    'No courier reaches the address',
    'It looks like fraud',
    'Another reason',
  ])
  expect(presses(api.calls)).toEqual([])
})

// W3
it('sends nothing without a reason or a note, and says what is missing', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())

  expect(dialog().getByText('Please choose why.')).toBeTruthy()
  expect(dialog().getByText('Please write a note for the shop.')).toBeTruthy()
  const why = dialog().getByRole('combobox', { name: 'Why' })
  expect(why.getAttribute('aria-invalid')).toBe('true')
  // Each message goes as soon as its field is filled, not at the next press.
  await userEvent.selectOptions(why, 'Another reason')
  expect(dialog().queryByText('Please choose why.')).toBeNull()
  expect(why.getAttribute('aria-invalid')).toBeNull()
  const note = dialog().getByRole('textbox', { name: 'Note for the shop' })
  await userEvent.type(note, '   ')
  expect(dialog().getByText('Please write a note for the shop.')).toBeTruthy()
  await userEvent.click(yes())

  expect(dialog().queryByText('Please choose why.')).toBeNull()
  expect(dialog().getByText('Please write a note for the shop.')).toBeTruthy()
  await userEvent.type(note, 'x')
  expect(dialog().queryByText('Please write a note for the shop.')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

it('lets no note grow longer than the API keeps', async () => {
  standInApi()
  show()
  await userEvent.click(button())

  expect(
    dialog().getByRole('textbox', { name: 'Note for the shop' }).getAttribute('maxlength'),
  ).toBe('500')
})

// W4
it('cancels with the status that the page showed, the reason and the note, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', CANCEL, CANCELLED)
  show(PACKED_IN_CASH)

  await filledIn('It looks like fraud', 'Three cards failed before this one.')
  await userEvent.click(yes())

  expect(await screen.findByText('The order is cancelled.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The order is cancelled.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([
    { from: 'PACKED', reason: 'SUSPECTED_FRAUD', note: 'Three cards failed before this one.' },
  ])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('keeps saying so and offers no second cancel once the page loaded the cancelled order', async () => {
  const api = standInApi()
  api.answers('post', CANCEL, CANCELLED)
  const { rerender } = show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByText('The order is cancelled.')

  // What router.refresh() brings: the same part of the page, with the order as the API has it now.
  rerender(
    <AdminCancel
      order={{ ...PAID, status: 'CANCELLED', allowedMoves: [], refundIfCancelledPaise: null }}
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('The order is cancelled.')
  expect(screen.queryByRole('button', { name: 'Cancel this order' })).toBeNull()
  expect(screen.queryByText('Cancelling needs JavaScript.')).toBeNull()
})

// W5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.answers('post', CANCEL, CANCELLED)
  const held = holdBack('POST', PRESSED, { onlyTheFirst: false })
  show()
  await filledIn()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  await screen.findByText('The order is cancelled.')

  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
})

it('keeps the dialog open when no answer came, and sends the same key when it is pressed again', async () => {
  const api = standInApi()
  api.refuses('post', CANCEL, 'service_unavailable', 503)
  show()
  await filledIn()

  await userEvent.click(yes())

  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', CANCEL, CANCELLED)
  await userEvent.click(yes())
  await screen.findByText('The order is cancelled.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
  expect(api.sent[1]).toEqual(api.sent[0])
})

it('asks again with a new key, and empty fields, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', CANCEL, 'move_note_needed', 400)
  show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByRole('alert')

  await userEvent.click(button())
  expect(dialog().getByRole<HTMLSelectElement>('combobox', { name: 'Why' }).value).toBe('')
  expect(
    dialog().getByRole<HTMLTextAreaElement>('textbox', { name: 'Note for the shop' }).value,
  ).toBe('')
  api.answers('post', CANCEL, CANCELLED)
  await userEvent.selectOptions(dialog().getByRole('combobox', { name: 'Why' }), 'Another reason')
  await userEvent.type(dialog().getByRole('textbox', { name: 'Note for the shop' }), 'Asked twice.')
  await userEvent.click(yes())

  await screen.findByText('The order is cancelled.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(2)
})

it('changes nothing when the admin goes back, or presses Escape', async () => {
  const api = standInApi()
  show()

  await filledIn()
  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))
  expect(screen.queryByRole('alertdialog')).toBeNull()
  await userEvent.click(button())
  screen.getByRole('alertdialog').dispatchEvent(new Event('cancel', { cancelable: true }))
  await vi.waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())

  expect(presses(api.calls)).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})

// W6
it.each([
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  [
    'order_being_shipped',
    409,
    'Shipping of this order began already, so it can only be finished now',
    true,
  ],
  ['cancel_reason_needed', 400, 'Please choose why the order is cancelled.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', CANCEL, code, status)
  show()
  await filledIn()

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  // Said once: the dialog is still in the page for a moment, and would say it a second time.
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})
