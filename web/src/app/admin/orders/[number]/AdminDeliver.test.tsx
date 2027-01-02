// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminDeliver, dayMistakeOf } from './AdminDeliver'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminDeliver>['order']

const DELIVER = '/api/v1/admin/orders/{number}/delivery'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/delivery'
const DELIVERED = {
  number: 'PK2612-00042',
  deliveredAt: '2026-12-27T10:00:00Z',
  deliveredOn: '2026-12-27',
}
// It left the shop on 24 December, and the page was loaded on 27 December, both days of India (#455).
const DAYS = { earliest: '2026-12-24', latest: '2026-12-27' }
const SHIPPED: Order = {
  number: 'PK2612-00042',
  status: 'SHIPPED',
  allowedMoves: ['DELIVERED', 'RTO'],
  paymentMethod: 'CASH_ON_DELIVERY',
  totalPaise: 2_999_900,
  deliveryDays: DAYS,
}

const show = (order: Order = SHIPPED) => render(<AdminDeliver order={order} />)
const button = () => screen.getByRole('button', { name: 'Mark as delivered' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Mark as delivered' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)
const dayField = () => dialog().getByLabelText<HTMLInputElement>('Delivered on')
async function give(day: string) {
  await userEvent.clear(dayField())
  if (day) await userEvent.type(dayField(), day)
}

// W1 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md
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
  // Declining a return moves it to delivered too, which is #151's to offer.
  ['with a return asked for', 'RETURN_REQUESTED', ['RETURNED', 'DELIVERED']],
  ['cancelled', 'CANCELLED', []],
  // The page decides nothing from rules of its own: only what the API allows now.
  ['shipped, when the API allows no move to delivered', 'SHIPPED', ['RTO']],
] as const)('shows nothing for an order that is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...SHIPPED, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

// W2
it('asks first, naming the order and the cash that the courier collects', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', { name: 'Mark order PK2612-00042 as delivered?' })
  expect(
    within(asked).getByText(
      'Do this once the courier says that the parcel reached the shopper. The shopper gets an email that it was delivered on that day.',
    ),
  ).toBeTruthy()
  expect(
    within(asked).getByText(
      'The courier collects ₹29,999 in cash. Record the cash here once the courier has paid it to the shop.',
    ),
  ).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

it('says nothing of cash for an order paid online', async () => {
  standInApi()
  show({ ...SHIPPED, paymentMethod: 'ONLINE' })

  await userEvent.click(button())

  expect(dialog().queryByText(/in cash/)).toBeNull()
})

// W3
it('delivers from the status that the page showed, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', DELIVER, DELIVERED)
  show()

  await userEvent.click(button())
  await userEvent.click(yes())

  expect(await screen.findByText('The order is delivered.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The order is delivered.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([{ from: 'SHIPPED', deliveredOn: '2026-12-27' }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('keeps saying so, and offers no second delivery, once the page loaded the delivered order', async () => {
  const api = standInApi()
  api.answers('post', DELIVER, DELIVERED)
  const { rerender } = show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByText('The order is delivered.')

  rerender(<AdminDeliver order={{ ...SHIPPED, status: 'DELIVERED', allowedMoves: [] }} />)

  expect(screen.getByRole('status').textContent).toBe('The order is delivered.')
  expect(screen.queryByRole('button', { name: 'Mark as delivered' })).toBeNull()
  expect(screen.queryByText('Marking an order as delivered needs JavaScript.')).toBeNull()

  // Once the order moved on, the page says where it is now, and this says nothing more.
  rerender(<AdminDeliver order={{ ...SHIPPED, status: 'RETURN_REQUESTED', allowedMoves: [] }} />)
  expect(screen.queryByText('The order is delivered.')).toBeNull()
})

// W4
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', DELIVER, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', DELIVER, DELIVERED)
  await userEvent.click(yes())
  await screen.findByText('The order is delivered.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', DELIVER, 'move_key_reused', 400)
  show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', DELIVER, DELIVERED)
  await userEvent.click(button())
  await userEvent.click(yes())

  await screen.findByText('The order is delivered.')
  expect(new Set(api.keys).size).toBe(2)
})

// W5
it.each([
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  ['order_not_found', 404, 'We could not find this order.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', DELIVER, code, status)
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

// W1 of docs/design/test/issue-455-day-of-delivery.md
it('asks the day of the delivery, today in India first, from the day on which it left', async () => {
  standInApi()
  show()

  await userEvent.click(button())

  expect(dayField().type).toBe('date')
  expect(dayField().value).toBe('2026-12-27')
  expect(dayField().min).toBe('2026-12-24')
  expect(dayField().max).toBe('2026-12-27')
  expect(dayField().required).toBe(true)
  expect(dayField().getAttribute('aria-describedby')).toBeTruthy()
  expect(
    dialog().getByText(
      'The day on which the courier delivered it, in India. The days to ask for a return count from this day.',
    ),
  ).toBeTruthy()
})

// W2 of #455
it.each(['2026-12-24', '2026-12-25'])(
  'delivers on an earlier day that the admin gives: %s',
  async (day) => {
    const api = standInApi()
    api.answers('post', DELIVER, { ...DELIVERED, deliveredOn: day })
    show()
    await userEvent.click(button())

    await give(day)
    await userEvent.click(yes())

    await screen.findByText('The order is delivered.')
    expect(api.sent).toEqual([{ from: 'SHIPPED', deliveredOn: day }])
  },
)

it('offers today again each time it asks, whatever was typed or said before', async () => {
  standInApi()
  show()
  await userEvent.click(button())
  await give('2026-12-28')
  await userEvent.click(yes())
  expect(dialog().getByText(/has not come yet/)).toBeTruthy()
  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))

  await userEvent.click(button())

  expect(dayField().value).toBe('2026-12-27')
  expect(dialog().queryByText(/has not come yet/)).toBeNull()
  expect(dayField().getAttribute('aria-invalid')).toBeNull()
})

// W3 of #455
it.each([
  ['no day', '', 'Please give the day on which the courier delivered it.'],
  [
    'a day before it left',
    '2026-12-23',
    'It left the shop on 24 December 2026, so it was delivered on that day or later.',
  ],
  [
    'a day to come',
    '2026-12-28',
    'This day has not come yet. Please give today or an earlier day.',
  ],
] as const)(
  'says under the field what is wrong with %s, and sends nothing',
  async (_, day, sentence) => {
    const api = standInApi()
    show()
    await userEvent.click(button())

    await give(day)
    await userEvent.click(yes())

    expect(dialog().getByText(sentence)).toBeTruthy()
    expect(dayField().getAttribute('aria-invalid')).toBe('true')
    expect(dayField().getAttribute('aria-describedby')).toContain(dialog().getByText(sentence).id)
    expect(screen.getByRole('alertdialog')).toBeTruthy()
    expect(presses(api.calls)).toEqual([])

    // A new day clears it, and goes.
    api.answers('post', DELIVER, { ...DELIVERED, deliveredOn: '2026-12-26' })
    await give('2026-12-26')
    expect(dialog().queryByText(sentence)).toBeNull()
    await userEvent.click(yes())
    await screen.findByText('The order is delivered.')
    expect(api.sent).toEqual([{ from: 'SHIPPED', deliveredOn: '2026-12-26' }])
  },
)

it('checks each day as the server does: from the day on which it left to today, both in', () => {
  expect(dayMistakeOf('2026-12-24', DAYS)).toBeUndefined()
  expect(dayMistakeOf('2026-12-27', DAYS)).toBeUndefined()
  expect(dayMistakeOf('2026-12-23', DAYS)).toContain('24 December 2026')
  expect(dayMistakeOf('2026-12-28', DAYS)).toContain('has not come yet')
  expect(dayMistakeOf('', DAYS)).toContain('Please give the day')
  // Without the days, the API alone decides, and only an empty field is stopped here.
  expect(dayMistakeOf('2020-01-01', undefined)).toBeUndefined()
  expect(dayMistakeOf('', undefined)).toContain('Please give the day')
})

// W4 of #455
it.each([
  [
    'delivered_before_shipping',
    'The parcel left the shop after this day, so it cannot have been delivered on it. Please give a later day.',
  ],
  [
    'delivered_in_the_future',
    'This day has not come yet in India. Please give today or an earlier day.',
  ],
] as const)(
  'says under the field why the API refused the day: %s, and the same key goes with another day',
  async (code, sentence) => {
    const api = standInApi()
    api.refuses('post', DELIVER, code, 400)
    show()
    await userEvent.click(button())

    await userEvent.click(yes())

    expect(await dialog().findByText(sentence)).toBeTruthy()
    expect(dayField().getAttribute('aria-invalid')).toBe('true')
    expect(screen.queryByRole('alert')).toBeNull()
    expect(refresh).not.toHaveBeenCalled()

    // The refusal wrote nothing, so the same key may go again with another day.
    api.answers('post', DELIVER, { ...DELIVERED, deliveredOn: '2026-12-26' })
    await give('2026-12-26')
    await userEvent.click(yes())
    await screen.findByText('The order is delivered.')
    expect(api.sent).toEqual([
      { from: 'SHIPPED', deliveredOn: '2026-12-27' },
      { from: 'SHIPPED', deliveredOn: '2026-12-26' },
    ])
    expect(new Set(api.keys).size).toBe(1)
  },
)
