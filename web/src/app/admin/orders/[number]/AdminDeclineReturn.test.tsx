// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminDeclineReturn } from './AdminDeclineReturn'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminDeclineReturn>['order']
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
const DELIVERED_AND_ASKED = [
  step('SHIPPED', 'DELIVERED', '2027-01-02T10:00:00Z'),
  step('DELIVERED', 'RETURN_REQUESTED', '2027-01-05T10:00:00Z'),
]
const DECLINED_STEP = step('RETURN_REQUESTED', 'DELIVERED', '2027-01-06T10:00:00Z')

const DECLINE = '/api/v1/admin/orders/{number}/return-decline'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/return-decline'
const DECLINED = { number: 'PK2612-00042', declinedAt: '2027-01-06T10:00:00Z' }
const WAITING: Order = {
  number: 'PK2612-00042',
  status: 'RETURN_REQUESTED',
  allowedMoves: ['RETURNED', 'DELIVERED'],
  history: DELIVERED_AND_ASKED,
}
const WHY = 'The seal is broken and the screen has a deep scratch.'

const show = (order: Order = WAITING) => render(<AdminDeclineReturn order={order} />)
const button = () => screen.getByRole('button', { name: 'Decline the return' })
const dialog = () => within(screen.getByRole('alertdialog'))
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)
const yes = () => dialog().getByRole('button', { name: 'Decline the return' })
const why = () => dialog().getByRole('textbox', { name: 'Why, for the shopper' })

async function filledIn(words = WHY) {
  await userEvent.click(button())
  await userEvent.type(why(), words)
}

// D1
it('is a real button while the order waits for its return, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['delivered', 'DELIVERED', ['RETURN_REQUESTED']],
  ['shipped', 'SHIPPED', ['DELIVERED', 'RTO']],
  ['returned', 'RETURNED', []],
] as const)('shows nothing for an order that is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...WAITING, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

// D2
it('asks first, naming the order and that the shopper reads why', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', {
    name: 'Decline the return of order PK2612-00042?',
  })
  expect(
    within(asked).getByText(
      'The shopper reads why in an email. The order is delivered again, and nothing else changes.',
    ),
  ).toBeTruthy()
  expect(within(asked).getByText('Write it as you would say it to them.')).toBeTruthy()
  expect(why().getAttribute('maxlength')).toBe('500')
  expect(presses(api.calls)).toEqual([])
})

// D3
it('sends nothing without a reason, also of spaces alone, and lets the message go once one is written', async () => {
  const api = standInApi()
  show()
  await userEvent.click(button())

  await userEvent.click(yes())

  expect(dialog().getByText('Please write why, for the shopper.')).toBeTruthy()
  expect(why().getAttribute('aria-invalid')).toBe('true')
  await userEvent.type(why(), '   ')
  await userEvent.click(yes())
  expect(dialog().getByText('Please write why, for the shopper.')).toBeTruthy()
  await userEvent.type(why(), 'x')
  expect(dialog().queryByText('Please write why, for the shopper.')).toBeNull()
  expect(presses(api.calls)).toEqual([])
})

// D4
it('declines with the status that the page showed and the reason, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', DECLINE, DECLINED)
  show()

  await filledIn()
  await userEvent.click(yes())

  expect(await screen.findByText('The return is declined.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The return is declined.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([{ from: 'RETURN_REQUESTED', note: WHY }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('keeps saying so and offers no second decline once the page loaded the delivered order', async () => {
  const api = standInApi()
  api.answers('post', DECLINE, DECLINED)
  const { rerender } = show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByText('The return is declined.')

  rerender(
    <AdminDeclineReturn
      order={{
        ...WAITING,
        status: 'DELIVERED',
        allowedMoves: ['RETURN_REQUESTED'],
        history: [...DELIVERED_AND_ASKED, DECLINED_STEP],
      }}
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('The return is declined.')
  expect(screen.queryByRole('button', { name: 'Decline the return' })).toBeNull()
  expect(screen.queryByText('Declining a return needs JavaScript.')).toBeNull()
})

it('stops saying so once the order took another step, such as a return asked for again', async () => {
  const api = standInApi()
  api.answers('post', DECLINE, DECLINED)
  const { rerender } = show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByText('The return is declined.')

  rerender(
    <AdminDeclineReturn
      order={{
        ...WAITING,
        history: [
          ...DELIVERED_AND_ASKED,
          DECLINED_STEP,
          step('DELIVERED', 'RETURN_REQUESTED', '2027-01-07T10:00:00Z'),
        ],
      }}
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('')
  expect(button()).toBeTruthy()
})

// D5
it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.answers('post', DECLINE, DECLINED)
  const held = holdBack('POST', PRESSED, { onlyTheFirst: false })
  show()
  await filledIn()

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  await screen.findByText('The return is declined.')

  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
})

it('keeps the dialog open when no answer came, and sends the same key and body when pressed again', async () => {
  const api = standInApi()
  api.refuses('post', DECLINE, 'service_unavailable', 503)
  show()
  await filledIn()

  await userEvent.click(yes())

  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', DECLINE, DECLINED)
  await userEvent.click(yes())
  await screen.findByText('The return is declined.')
  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
  expect(api.sent[1]).toEqual(api.sent[0])
})

it('asks again with a new key and an empty reason after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', DECLINE, 'move_key_reused', 400)
  show()
  await filledIn()
  await userEvent.click(yes())
  await screen.findByRole('alert')

  await userEvent.click(button())
  expect(why()).toHaveProperty('value', '')
  api.answers('post', DECLINE, DECLINED)
  await userEvent.type(why(), 'Opened and used.')
  await userEvent.click(yes())

  await screen.findByText('The return is declined.')
  expect(new Set(api.keys).size).toBe(2)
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

// D6
it.each([
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  ['move_note_needed', 400, 'Please say in the note why.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', DECLINE, code, status)
  show()
  await filledIn()

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getAllByRole('alert', { hidden: true })).toHaveLength(1)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})
