// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminAskReturn } from './AdminAskReturn'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminAskReturn>['order']
type Step = Order['history'][number]

const step = (from: Step['from'], to: Step['to'], at: string): Step => ({
  from,
  to,
  by: 'ADMIN',
  byId: 'ramesh',
  note: null,
  reason: null,
  at,
})
const SHIPPED_AND_DELIVERED = [
  step('PACKED', 'SHIPPED', '2027-01-01T10:00:00Z'),
  step('SHIPPED', 'DELIVERED', '2027-01-02T10:00:00Z'),
]
const ASKED_STEP = step('DELIVERED', 'RETURN_REQUESTED', '2027-01-05T10:00:00Z')

const ASK = '/api/v1/admin/orders/{number}/return-request'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/return-request'
const ASKED = { number: 'PK2612-00042', askedAt: '2027-01-05T10:00:00Z' }
const DELIVERED: Order = {
  number: 'PK2612-00042',
  status: 'DELIVERED',
  allowedMoves: ['RETURN_REQUESTED'],
  history: SHIPPED_AND_DELIVERED,
}

const show = (order: Order = DELIVERED, until: string | null = '9 January 2027') =>
  render(<AdminAskReturn order={order} until={until} />)
const button = () => screen.getByRole('button', { name: 'Record a return asked for' })
const dialog = () => within(screen.getByRole('alertdialog'))
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)
const yes = () => dialog().getByRole('button', { name: 'Record the return' })

async function filledIn(reason = 'It arrived damaged', note = 'She says the screen was cracked.') {
  await userEvent.click(button())
  await userEvent.selectOptions(dialog().getByRole('combobox', { name: 'Why' }), reason)
  if (note) await userEvent.type(dialog().getByRole('textbox', { name: 'Note for the shop' }), note)
}

// A1
it('is a real button while a return may be asked for, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['delivered, after its window', 'DELIVERED', []],
  ['shipped', 'SHIPPED', ['DELIVERED', 'RTO']],
  ['waiting for its return', 'RETURN_REQUESTED', ['RETURNED', 'DELIVERED']],
] as const)('shows nothing for an order that is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...DELIVERED, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

// A2
it('asks first, naming the order, the last day, what the shopper is told and the three reasons', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', { name: 'Record a return of order PK2612-00042?' })
  expect(within(asked).getByText('A return may be asked for until 9 January 2027.')).toBeTruthy()
  expect(
    within(asked).getByText(
      'The shopper gets an email that we arrange how it comes back, at no cost to them. The order then waits for its return until an admin accepts or declines it.',
    ),
  ).toBeTruthy()
  expect(within(asked).getByText('The shopper is told this in the email.')).toBeTruthy()
  expect(within(asked).getByText('What the shopper said. They never see it.')).toBeTruthy()
  expect(
    within(asked)
      .getAllByRole('option')
      .map((option) => option.textContent),
  ).toEqual(['Choose why', 'It arrived damaged', 'It does not work', 'It is not what was ordered'])
  expect(
    within(asked).getByRole('textbox', { name: 'Note for the shop' }).getAttribute('maxlength'),
  ).toBe('500')
  expect(presses(api.calls)).toEqual([])
})

it('says no last day that the server did not write', async () => {
  standInApi()
  show(DELIVERED, null)

  await userEvent.click(button())

  expect(dialog().queryByText(/may be asked for until/)).toBeNull()
})

// A3
it('sends nothing without a reason, says so, and lets the message go once one is chosen', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())

  expect(dialog().getByText('Please choose why the shopper asks.')).toBeTruthy()
  const why = dialog().getByRole('combobox', { name: 'Why' })
  expect(why.getAttribute('aria-invalid')).toBe('true')
  await userEvent.selectOptions(why, 'It does not work')
  expect(dialog().queryByText('Please choose why the shopper asks.')).toBeNull()
  expect(why.getAttribute('aria-invalid')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

// A4
it.each([
  ['It arrived damaged', 'DAMAGED'],
  ['It does not work', 'FAULTY'],
  ['It is not what was ordered', 'WRONG_ITEM'],
] as const)(
  'records "%s" with the status that the page showed and the note, says so, and loads the order again',
  async (words, reason) => {
    const api = standInApi()
    api.answers('post', ASK, ASKED)
    show()

    await filledIn(words, 'Called on Monday.')
    await userEvent.click(yes())

    expect(await screen.findByText('The return is recorded as asked for.')).toBeTruthy()
    expect(screen.getByRole('status').textContent).toBe('The return is recorded as asked for.')
    expect(screen.queryByRole('alertdialog')).toBeNull()
    expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
    expect(api.sent).toEqual([{ from: 'DELIVERED', reason, note: 'Called on Monday.' }])
    expect(api.keys).toHaveLength(1)
    expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(refresh).toHaveBeenCalledOnce()
  },
)

it('records a return without a note', async () => {
  const api = standInApi()
  api.answers('post', ASK, ASKED)
  show()

  await filledIn('It arrived damaged', '')
  await userEvent.click(yes())

  await screen.findByText('The return is recorded as asked for.')
  expect(api.sent).toEqual([{ from: 'DELIVERED', reason: 'DAMAGED', note: '' }])
})

it('keeps saying so and offers no second request once the page loaded the order that waits', async () => {
  const api = standInApi()
  api.answers('post', ASK, ASKED)
  const { rerender } = show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByText('The return is recorded as asked for.')

  // What router.refresh() brings: the same part of the page, with the order as the API has it now.
  rerender(
    <AdminAskReturn
      order={{
        ...DELIVERED,
        status: 'RETURN_REQUESTED',
        allowedMoves: ['RETURNED', 'DELIVERED'],
        history: [...SHIPPED_AND_DELIVERED, ASKED_STEP],
      }}
      until="9 January 2027"
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('The return is recorded as asked for.')
  expect(screen.queryByRole('button', { name: 'Record a return asked for' })).toBeNull()
  expect(screen.queryByText('Recording a return needs JavaScript.')).toBeNull()
})

it('stops saying so once the order took another step, such as a decline that made it delivered again', async () => {
  const api = standInApi()
  api.answers('post', ASK, ASKED)
  const { rerender } = show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByText('The return is recorded as asked for.')

  rerender(
    <AdminAskReturn
      order={{
        ...DELIVERED,
        history: [
          ...SHIPPED_AND_DELIVERED,
          ASKED_STEP,
          step('RETURN_REQUESTED', 'DELIVERED', '2027-01-06T10:00:00Z'),
        ],
      }}
      until="9 January 2027"
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('')
  expect(button()).toBeTruthy()
})

// A5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.answers('post', ASK, ASKED)
  const held = holdBack('POST', PRESSED, { onlyTheFirst: false })
  show()
  await filledIn()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  await screen.findByText('The return is recorded as asked for.')

  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
})

it('keeps the dialog open when no answer came, and sends the same key and body when pressed again', async () => {
  const api = standInApi()
  api.refuses('post', ASK, 'service_unavailable', 503)
  show()
  await filledIn()

  await userEvent.click(yes())

  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', ASK, ASKED)
  await userEvent.click(yes())
  await screen.findByText('The return is recorded as asked for.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
  expect(api.sent[1]).toEqual(api.sent[0])
})

it('asks again with a new key, and empty fields, after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', ASK, 'move_key_reused', 400)
  show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByRole('alert')

  await userEvent.click(button())
  expect(dialog().getByRole<HTMLSelectElement>('combobox', { name: 'Why' }).value).toBe('')
  expect(
    dialog().getByRole<HTMLTextAreaElement>('textbox', { name: 'Note for the shop' }).value,
  ).toBe('')
  api.answers('post', ASK, ASKED)
  await userEvent.selectOptions(dialog().getByRole('combobox', { name: 'Why' }), 'It does not work')
  await userEvent.click(yes())

  await screen.findByText('The return is recorded as asked for.')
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

// A6
it.each([
  ['return_window_over', 409, 'The time to ask for a return of this order has ended.', true],
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  ['move_key_reused', 400, 'Something went wrong', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', ASK, code, status)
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
