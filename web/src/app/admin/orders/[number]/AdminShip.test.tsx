// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminShip } from './AdminShip'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Props = ComponentProps<typeof AdminShip>
type Order = Props['order']

const SHIP = '/api/v1/admin/orders/{number}/shipment'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/shipment'
const SWIFT = '01a2abf3-0000-7000-8000-000000000001'
const OLD_POST = '01a2abf3-0000-7000-8000-000000000002'
const TOWN = '01a2abf3-0000-7000-8000-000000000003'
const COURIERS: Props['couriers'] = [
  { id: SWIFT, name: 'Swift Couriers', status: 'OFFERED' },
  { id: TOWN, name: 'Town Post', status: 'OFFERED' },
  { id: OLD_POST, name: 'Old Post', status: 'HIDDEN' },
]
const SHIPPED = {
  number: 'PK2612-00042',
  shippedAt: '2026-12-25T10:00:00Z',
  invoiceNumber: 'PK/26-27/000123',
  shipment: {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 123',
    trackingLink: 'https://courier.example/track/AWB%20123',
    shippedAt: '2026-12-25T10:00:00Z',
  },
}
const PACKED: Order = {
  number: 'PK2612-00042',
  status: 'PACKED',
  allowedMoves: ['SHIPPED', 'CANCELLED'],
  shipRequest: null,
}
const BEGAN: Order = {
  ...PACKED,
  allowedMoves: ['SHIPPED'],
  shipRequest: {
    courierId: OLD_POST,
    trackingNumber: 'OP-77',
    askedBy: 'ramesh',
    askedAt: '2026-12-25T09:00:00Z',
  },
}
const BEGAN_IN_WORDS =
  'Shipping began 25 December 2026 at 2:30 pm with Old Post, tracking number OP-77, and did not finish.'

const show = (order: Order = PACKED, couriers = COURIERS, began: string | null = null) =>
  render(<AdminShip order={order} couriers={couriers} began={began} />)
const button = () => screen.getByRole('button', { name: 'Ship this order' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Ship the order' })
const courier = () => dialog().getByRole('combobox', { name: 'Courier' })
const number = () => dialog().getByRole('textbox', { name: 'Tracking number' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

async function filledIn(name = 'Swift Couriers', typed = 'AWB 123') {
  await userEvent.click(button())
  await userEvent.selectOptions(courier(), name)
  await userEvent.type(number(), typed)
}

// W2 of docs/design/test/issue-149-pack-and-ship.md
it('is a real button for a packed order, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['confirmed', ['PACKED', 'CANCELLED']],
  ['shipped', ['DELIVERED', 'RTO']],
  ['cancelled', []],
] as const)('shows nothing for an order that is %s', (_, allowedMoves) => {
  standInApi()
  const { container } = show({ ...PACKED, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

it('asks for the courier among those that the shop offers, and the tracking number', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', { name: 'Ship order PK2612-00042?' })
  expect(
    within(asked).getByText(
      'Its GST invoice is issued now, and the shopper gets an email with the tracking link. A shipped order cannot be cancelled.',
    ),
  ).toBeTruthy()
  expect(
    within(asked)
      .getAllByRole('option')
      .map((option) => option.textContent),
  ).toEqual(['Choose the courier', 'Swift Couriers', 'Town Post'])
  expect(number().getAttribute('maxlength')).toBe('40')
  expect(within(asked).getByText("As the courier's receipt shows it.")).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

it('sends nothing without a courier or a number, and says what is missing', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())

  expect(dialog().getByText('Please choose the courier.')).toBeTruthy()
  expect(dialog().getByText('Please type the tracking number.')).toBeTruthy()
  expect(courier().getAttribute('aria-invalid')).toBe('true')
  // Each message goes as soon as its field is filled, not at the next press.
  await userEvent.selectOptions(courier(), 'Town Post')
  expect(dialog().queryByText('Please choose the courier.')).toBeNull()
  await userEvent.type(number(), '   ')
  await userEvent.click(yes())
  expect(dialog().getByText('Please type the tracking number.')).toBeTruthy()
  await userEvent.type(number(), 'x')
  expect(dialog().queryByText('Please type the tracking number.')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

it('ships with the status that the page showed, the courier and the number, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show()

  await filledIn('Town Post', ' TP-42 ')
  await userEvent.click(yes())

  expect(
    await screen.findByText(
      'The order is shipped. The shopper gets an email with the tracking link.',
    ),
  ).toBeTruthy()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  // The API tidies the number, as it does every text.
  expect(api.sent).toEqual([{ from: 'PACKED', courierId: TOWN, trackingNumber: ' TP-42 ' }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', SHIP, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await filledIn()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', SHIP, SHIPPED)
  await userEvent.click(yes())
  await screen.findByText('The order is shipped. The shopper gets an email with the tracking link.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
  expect(api.sent[1]).toEqual(api.sent[0])
})

it('makes a new key for a new dialog, also after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', SHIP, 'service_unavailable', 503)
  show()
  await filledIn()
  await userEvent.click(yes())
  expect(await dialog().findByRole('alert')).toBeTruthy()
  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))

  api.answers('post', SHIP, SHIPPED)
  await filledIn('Swift Couriers', 'AWB 456')
  await userEvent.click(yes())
  await screen.findByText('The order is shipped. The shopper gets an email with the tracking link.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(2)
})

it('puts a number that the API refused on its field, and keeps the dialog open', async () => {
  const api = standInApi()
  api.refuses('post', SHIP, 'tracking_number_invalid', 400)
  show()
  await filledIn()

  await userEvent.click(yes())

  expect(
    await dialog().findByText('A tracking number has one to forty letters, digits or signs.'),
  ).toBeTruthy()
  expect(number().getAttribute('aria-invalid')).toBe('true')
  expect(refresh).not.toHaveBeenCalled()
})

// W3
it.each([
  [
    'order_being_shipped',
    409,
    'Shipping of this order began already, so it can only be finished now',
    true,
  ],
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  ['courier_hidden', 409, 'The shop no longer offers this courier.', true],
  ['invoice_settings_incomplete', 409, 'The tax settings lack something', false],
  ['invoice_state_changed', 409, 'The shop has moved to another state', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', SHIP, code, status)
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

it('asks again with a new key, and empty fields, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', SHIP, 'invoice_settings_incomplete', 409)
  show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByRole('alert')

  await userEvent.click(button())
  expect((courier() as HTMLSelectElement).value).toBe('')
  expect((number() as HTMLInputElement).value).toBe('')
  api.answers('post', SHIP, SHIPPED)
  await userEvent.selectOptions(courier(), 'Swift Couriers')
  await userEvent.type(number(), 'AWB 123')
  await userEvent.click(yes())

  await screen.findByText('The order is shipped. The shopper gets an email with the tracking link.')
  expect(new Set(api.keys).size).toBe(2)
})

// W4
it('says how a shipping that did not finish began, and finishes it with the same parcel', async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show(BEGAN, COURIERS, BEGAN_IN_WORDS)

  expect(screen.getByText(BEGAN_IN_WORDS)).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Ship this order' })).toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Finish shipping' }))

  await screen.findByText('The order is shipped. The shopper gets an email with the tracking link.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(api.sent).toEqual([{ from: 'PACKED', courierId: OLD_POST, trackingNumber: 'OP-77' }])
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('finishes with the same key after an answer that never came, and a new one after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', SHIP, 'service_unavailable', 503)
  show(BEGAN, COURIERS, BEGAN_IN_WORDS)
  const finish = () => screen.getByRole('button', { name: 'Finish shipping' })

  await userEvent.click(finish())
  await screen.findByRole('alert')
  api.refuses('post', SHIP, 'invoice_settings_incomplete', 409)
  await userEvent.click(finish())
  await vi.waitFor(() => expect(presses(api.calls)).toHaveLength(2))
  api.answers('post', SHIP, SHIPPED)
  await userEvent.click(finish())
  await screen.findByText('The order is shipped. The shopper gets an email with the tracking link.')

  expect(api.keys[1]).toBe(api.keys[0])
  expect(api.keys[2]).not.toBe(api.keys[1])
})

// W5
it('offers no shipping while the shop offers no courier, and leads to the couriers', () => {
  const api = standInApi()
  show(PACKED, [{ id: OLD_POST, name: 'Old Post', status: 'HIDDEN' }])

  expect(screen.queryByRole('button', { name: 'Ship this order' })).toBeNull()
  expect(
    screen.getByText('The shop offers no courier yet, so this order cannot be shipped.', {
      exact: false,
    }),
  ).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Add a courier' }).getAttribute('href')).toBe(
    '/admin/couriers/new',
  )
  expect(api.calls).toEqual([])
})

it('changes nothing when the admin goes back', async () => {
  const api = standInApi()
  show()

  await filledIn()
  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))

  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})
