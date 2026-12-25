// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { ShownOrder } from '@/lib/orders'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { SHOWN, WAITING } from '@/test/orders'
import { CancelOrder } from './CancelOrder'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const CANCEL = '/api/v1/orders/{number}/cancellation'
const PRESSED = '/api/v1/orders/PK2612-00042/cancellation'
const CANCELLED = { number: 'PK2612-00042', cancelledAt: '2026-12-24T10:00:00Z' }
const PAID: ShownOrder = {
  ...SHOWN,
  paymentMethod: 'ONLINE',
  paymentStatus: 'CAPTURED',
  totalPaise: 6004750,
}

const show = (order: ShownOrder = SHOWN) => render(<CancelOrder order={order} />)
const button = () => screen.getByRole('button', { name: 'Cancel order' })
const question = () => within(screen.getByRole('alertdialog'))
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

async function confirmed() {
  await userEvent.click(button())
  await userEvent.click(question().getByRole('button', { name: 'Cancel the order' }))
}

// W1
it('is a real button, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it('shows nothing for an order that the shopper may not cancel', () => {
  standInApi()
  const { container } = show({ ...SHOWN, status: 'PACKED', cancellable: false })

  expect(container.textContent).toBe('')
})

// W2
it.each([
  [
    'paid online',
    PAID,
    'We give back all ₹60,047.50 to the account or card that you paid with. Your bank shows it within 7 working days.',
  ],
  ['to be paid in cash', SHOWN, 'It was to be paid in cash on delivery, so you pay nothing.'],
  [
    'waiting for its payment',
    { ...WAITING, number: 'PK2612-00042' },
    'It is not paid yet. If money left your account for this order, it goes back to you by itself.',
  ],
])(
  'asks first, naming the order and what becomes of the money of an order %s',
  async (_, order, money) => {
    const api = standInApi()
    show(order)

    await userEvent.click(button())

    const dialog = screen.getByRole('alertdialog', { name: 'Cancel order PK2612-00042?' })
    expect(
      within(dialog)
        .getAllByRole('paragraph')
        .map((line) => line.textContent),
    ).toEqual(['We will not pack or send it, and a cancel cannot be undone.', money])
    expect(presses(api.calls)).toEqual([])
  },
)

// W3
it('cancels with the status that the page showed, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', CANCEL, CANCELLED)
  show()

  await confirmed()

  expect(await screen.findByText('Your order is cancelled.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('Your order is cancelled.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([{ from: 'CONFIRMED' }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('keeps saying so and offers no second cancel once the page loaded the cancelled order', async () => {
  const api = standInApi()
  api.answers('post', CANCEL, CANCELLED)
  const { rerender } = show()
  await confirmed()
  await screen.findByText('Your order is cancelled.')

  // What router.refresh() brings: the same part of the page, with the order as the API has it now.
  rerender(<CancelOrder order={{ ...SHOWN, status: 'CANCELLED', cancellable: false }} />)

  expect(screen.getByRole('status').textContent).toBe('Your order is cancelled.')
  expect(screen.queryByRole('button', { name: 'Cancel order' })).toBeNull()
  expect(screen.queryByText('Cancelling needs JavaScript.')).toBeNull()
})

it('sends PENDING_PAYMENT for an order that waits for its payment', async () => {
  const api = standInApi()
  api.answers('post', '/api/v1/orders/{number}/cancellation', {
    ...CANCELLED,
    number: WAITING.number,
  })
  show(WAITING)

  await confirmed()

  await vi.waitFor(() => expect(api.sent).toEqual([{ from: 'PENDING_PAYMENT' }]))
})

// W4
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.answers('post', CANCEL, CANCELLED)
  const held = holdBack('POST', PRESSED, { onlyTheFirst: false })
  show()
  await userEvent.click(button())
  const yes = question().getByRole('button', { name: 'Cancel the order' })

  await userEvent.click(yes)
  await userEvent.click(yes)
  expect(held.held()).toBe(1)
  held.letGo()
  await screen.findByText('Your order is cancelled.')

  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
})

it('keeps the question open when no answer came, and sends the same key when it is pressed again', async () => {
  const api = standInApi()
  api.refuses('post', CANCEL, 'service_unavailable', 503)
  show()

  await confirmed()

  expect(await question().findByRole('alert')).toBeTruthy()
  api.answers('post', CANCEL, CANCELLED)
  await userEvent.click(question().getByRole('button', { name: 'Cancel the order' }))
  await screen.findByText('Your order is cancelled.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', CANCEL, 'payment_being_checked', 409)
  show()
  await confirmed()
  await screen.findByRole('alert')

  api.answers('post', CANCEL, CANCELLED)
  await confirmed()

  await screen.findByText('Your order is cancelled.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(2)
})

// W5
it('changes nothing when the shopper goes back, or presses Escape', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())
  await userEvent.click(question().getByRole('button', { name: 'Go back' }))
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
    'payment_being_checked',
    409,
    'We are checking a payment of this order, so it cannot be cancelled just now.',
    false,
  ],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', CANCEL, code, status)
  show()

  await confirmed()

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  // Said once: the dialog is still in the page for a moment, and would say it a second time.
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})
