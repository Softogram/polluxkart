// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { holdBack } from '@/test/held'
import { AdminPack } from './AdminPack'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

type Order = ComponentProps<typeof AdminPack>['order']

const PACK = '/api/v1/admin/orders/{number}/packing'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/packing'
const PACKED = { number: 'PK2612-00042', packedAt: '2026-12-25T10:00:00Z' }
const CONFIRMED: Order = {
  number: 'PK2612-00042',
  status: 'CONFIRMED',
  allowedMoves: ['PACKED', 'CANCELLED'],
}

const show = (order: Order = CONFIRMED) => render(<AdminPack order={order} />)
const button = () => screen.getByRole('button', { name: 'Mark as packed' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Mark as packed' })
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

// W1 of docs/design/test/issue-149-pack-and-ship.md
it('is a real button for a confirmed order, and asks nothing before it is pressed', () => {
  standInApi()
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['packed', ['SHIPPED', 'CANCELLED']],
  ['shipped', ['DELIVERED', 'RTO']],
  ['waiting for its payment', []],
  ['cancelled', []],
] as const)('shows nothing for an order that is %s', (_, allowedMoves) => {
  standInApi()
  const { container } = show({ ...CONFIRMED, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

it('asks first, and says that the shopper can no longer cancel a packed order', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  const asked = screen.getByRole('alertdialog', { name: 'Mark order PK2612-00042 as packed?' })
  expect(
    within(asked).getByText(
      'Once it is packed, the shopper can no longer cancel it. You can still cancel it here.',
    ),
  ).toBeTruthy()
  expect(presses(api.calls)).toEqual([])
})

it('packs with the status that the page showed, says so, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', PACK, PACKED)
  show()

  await userEvent.click(button())
  await userEvent.click(yes())

  expect(await screen.findByText('The order is packed.')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('The order is packed.')
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(api.sent).toEqual([{ from: 'CONFIRMED' }])
  expect(api.keys).toHaveLength(1)
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('keeps saying so, and offers no second packing, once the page loaded the packed order', async () => {
  const api = standInApi()
  api.answers('post', PACK, PACKED)
  const { rerender } = show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByText('The order is packed.')

  rerender(
    <AdminPack
      order={{ ...CONFIRMED, status: 'PACKED', allowedMoves: ['SHIPPED', 'CANCELLED'] }}
    />,
  )

  expect(screen.getByRole('status').textContent).toBe('The order is packed.')
  expect(screen.queryByRole('button', { name: 'Mark as packed' })).toBeNull()
  expect(screen.queryByText('Packing needs JavaScript.')).toBeNull()
})

it('says no more that it is packed once the page loaded the order shipped', async () => {
  const api = standInApi()
  api.answers('post', PACK, PACKED)
  const { rerender, container } = show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByText('The order is packed.')

  rerender(
    <AdminPack order={{ ...CONFIRMED, status: 'SHIPPED', allowedMoves: ['DELIVERED', 'RTO'] }} />,
  )

  expect(container.textContent).toBe('')
})

it('sends one request at a time, and the same key again after an answer that never came', async () => {
  const api = standInApi()
  api.refuses('post', PACK, 'service_unavailable', 503)
  const held = holdBack('POST', PRESSED)
  show()
  await userEvent.click(button())

  await userEvent.click(yes())
  await userEvent.click(yes())
  expect(held.held()).toBe(1)
  held.letGo()
  expect(await dialog().findByRole('alert')).toBeTruthy()
  api.answers('post', PACK, PACKED)
  await userEvent.click(yes())
  await screen.findByText('The order is packed.')

  expect(presses(api.calls)).toHaveLength(2)
  expect(new Set(api.keys).size).toBe(1)
})

it('asks again with a new key after a refusal', async () => {
  const api = standInApi()
  api.refuses('post', PACK, 'move_key_reused', 400)
  show()
  await userEvent.click(button())
  await userEvent.click(yes())
  await screen.findByRole('alert')

  api.answers('post', PACK, PACKED)
  await userEvent.click(button())
  await userEvent.click(yes())

  await screen.findByText('The order is packed.')
  expect(new Set(api.keys).size).toBe(2)
})

it.each([
  ['order_status_changed', 409, 'Somebody changed this order since you looked.', true],
  ['illegal_transition', 409, 'This order cannot do that now.', true],
  ['order_not_found', 404, 'We could not find this order.', false],
] as const)('says why it was refused: %s', async (code, status, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', PACK, code, status)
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
