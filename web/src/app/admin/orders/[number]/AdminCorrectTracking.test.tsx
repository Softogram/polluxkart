// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminCorrectTracking } from './AdminCorrectTracking'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminCorrectTracking>['order']

const CORRECT = '/api/v1/admin/orders/{number}/tracking-number'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/tracking-number'
const PARCEL = { courier: 'Swift Couriers', trackingNumber: 'AWB 123' }
const SHIPPED: Order = { number: 'PK2612-00042', status: 'SHIPPED', correctableParcel: 'SALE' }
const REPLACING: Order = {
  ...SHIPPED,
  status: 'REPLACEMENT_SHIPPED',
  correctableParcel: 'REPLACEMENT',
}
const CORRECTED = {
  number: 'PK2612-00042',
  parcel: 'SALE',
  correctedAt: '2027-01-02T10:00:00Z',
  shipment: {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 124',
    trackingLink: 'https://courier.example/track/AWB%20124',
    shippedAt: '2027-01-01T10:00:00Z',
  },
} as const

const show = (order: Order = SHIPPED, replacement = false) =>
  render(<AdminCorrectTracking order={order} parcel={PARCEL} replacement={replacement} />)
const button = () => screen.getByRole('button', { name: 'Correct the tracking number' })
const dialog = () => within(screen.getByRole('alertdialog'))
const field = () => dialog().getByRole('textbox', { name: /Right tracking number/ })
const yes = () => dialog().getByRole('button', { name: 'Correct the number' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

// W1 of docs/design/test/issue-453-correct-tracking-number.md
it('is a real button for the parcel that the API names, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['no parcel may be corrected', SHIPPED, null, false],
  ['the replacement may be, for the sale', REPLACING, 'REPLACEMENT', false],
  ['the sale may be, for the replacement', SHIPPED, 'SALE', true],
] as const)('shows nothing when %s', (_, order, correctableParcel, replacement) => {
  standInApi()
  const { container } = show({ ...order, correctableParcel }, replacement)

  expect(container.textContent).toBe('')
})

// W2
it('asks first, naming the courier and the number now, and saying what happens', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', {
    name: 'Correct the tracking number of order PK2612-00042?',
  })
  expect(
    within(asked).getByText('It left with Swift Couriers, tracking number AWB 123.'),
  ).toBeTruthy()
  expect(
    within(asked).getByText(
      'The courier stays as it is. The shopper gets an email with the right number and link, and the history keeps both numbers.',
    ),
  ).toBeTruthy()
  expect(field().getAttribute('maxlength')).toBe('40')
  expect((field() as HTMLInputElement).value).toBe('')
  expect(presses(api.calls)).toEqual([])
})

it('names the replacement in its own words', async () => {
  standInApi()
  show(REPLACING, true)

  await userEvent.click(button())

  expect(
    screen.getByRole('alertdialog', {
      name: 'Correct the tracking number of the replacement of order PK2612-00042?',
    }),
  ).toBeTruthy()
})

it('sends the status and the number that the page showed, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', CORRECT, CORRECTED)
  show()

  await userEvent.click(button())
  await userEvent.type(field(), ' AWB 124 ')
  await userEvent.click(yes())

  const news =
    'The tracking number is corrected. The shopper gets an email with the right number and link.'
  expect(await screen.findByText(news)).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe(news)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  // The API tidies the number; the page sends it as typed.
  expect(api.sent).toEqual([{ from: 'SHIPPED', was: 'AWB 123', trackingNumber: ' AWB 124 ' }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends the replacement from its own status', async () => {
  const api = standInApi()
  api.answers('post', CORRECT, { ...CORRECTED, parcel: 'REPLACEMENT' })
  show(REPLACING, true)

  await userEvent.click(button())
  await userEvent.type(field(), 'AGAIN 2')
  await userEvent.click(yes())

  expect(
    await screen.findByText(
      'The tracking number of the replacement is corrected. The shopper gets an email with the right number and link.',
    ),
  ).toBeTruthy()
  expect(api.sent).toEqual([
    { from: 'REPLACEMENT_SHIPPED', was: 'AWB 123', trackingNumber: 'AGAIN 2' },
  ])
})

// W4
it('refuses an empty number in the window, with nothing sent, and a new window starts empty', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.type(field(), '   ')
  await userEvent.click(yes())

  expect(dialog().getByText('Please type the right tracking number.')).toBeTruthy()
  expect(field().getAttribute('aria-invalid')).toBe('true')
  expect(presses(api.calls)).toEqual([])

  await userEvent.click(dialog().getByRole('button', { name: 'Go back' }))
  await userEvent.click(button())
  expect((field() as HTMLInputElement).value).toBe('')
  expect(dialog().queryByText('Please type the right tracking number.')).toBeNull()
})

it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', CORRECT, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())
  await userEvent.type(field(), 'AWB 124')

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', CORRECT, CORRECTED)
  await userEvent.click(yes())
  await screen.findByText(/The tracking number is corrected/)

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', CORRECT, 'correction_key_reused', 400)
  show()
  await userEvent.click(button())
  await userEvent.type(field(), 'AWB 124')
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', CORRECT, CORRECTED)
  await userEvent.click(button())
  await userEvent.type(field(), 'AWB 124')
  await userEvent.click(yes())

  await screen.findByText(/The tracking number is corrected/)
  expect(new Set(api.keys).size).toBe(2)
})

// W3
it.each([
  ['tracking_number_unchanged', 'This is the tracking number that the parcel has now.'],
  ['tracking_number_invalid', 'A tracking number has one to forty letters, digits or signs.'],
] as const)('keeps the window open with %s under the field', async (code, sentence) => {
  const api = standInApi()
  api.refuses('post', CORRECT, code, 400)
  show()
  await userEvent.click(button())
  await userEvent.type(field(), 'AWB 123')

  await userEvent.click(yes())

  expect(await dialog().findByText(new RegExp(sentence))).toBeTruthy()
  expect(field().getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByRole('alertdialog')).toBeTruthy()
  expect(refresh).not.toHaveBeenCalled()
})

it.each([
  [
    'tracking_number_changed',
    409,
    'Somebody corrected this tracking number since you looked.',
    true,
  ],
  [
    'tracking_not_correctable',
    409,
    'This parcel was delivered or came back since you looked',
    true,
  ],
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['order_not_found', 404, 'We could not find this order.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', CORRECT, code, status)
  show()
  await userEvent.click(button())
  await userEvent.type(field(), 'AWB 124')

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})

it('keeps saying why once the page loaded a parcel that may not be corrected any more', async () => {
  const api = standInApi()
  api.refuses('post', CORRECT, 'tracking_not_correctable', 409)
  const { rerender } = show()
  await userEvent.click(button())
  await userEvent.type(field(), 'AWB 124')
  await userEvent.click(yes())
  await screen.findByRole('alert')

  rerender(
    <AdminCorrectTracking
      order={{ ...SHIPPED, status: 'DELIVERED', correctableParcel: null }}
      parcel={PARCEL}
    />,
  )

  expect(screen.getByRole('alert').textContent).toContain('delivered or came back')
  expect(screen.queryByRole('button', { name: 'Correct the tracking number' })).toBeNull()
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
