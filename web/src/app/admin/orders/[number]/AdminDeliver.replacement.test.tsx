// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { AdminDeliver } from './AdminDeliver'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

// The ids are those of docs/design/test/issue-435-ship-replacement.md.

type Order = ComponentProps<typeof AdminDeliver>['order']

const DELIVER = '/api/v1/admin/orders/{number}/replacement-delivery'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/replacement-delivery'
const SALE = '/api/v1/admin/orders/PK2612-00042/delivery'
const DELIVERED = {
  number: 'PK2612-00042',
  deliveredAt: '2026-12-31T10:00:00Z',
  deliveredOn: '2026-12-31',
}
const ON_ITS_WAY: Order = {
  number: 'PK2612-00042',
  status: 'REPLACEMENT_SHIPPED',
  allowedMoves: ['REPLACED'],
  paymentMethod: 'CASH_ON_DELIVERY',
  totalPaise: 2_999_900,
  // The replacement left on 29 December, and the page was loaded on 31 December (#455).
  deliveryDays: { earliest: '2026-12-29', latest: '2026-12-31' },
}

const show = (order: Order = ON_ITS_WAY) => render(<AdminDeliver order={order} replacement />)
const button = () => screen.getByRole('button', { name: 'Mark the replacement as delivered' })
const dialog = () => within(screen.getByRole('alertdialog'))

// W5
it.each([
  ['due', 'REPLACEMENT_DUE', ['REPLACEMENT_SHIPPED']],
  ['shipped as a sale', 'SHIPPED', ['DELIVERED', 'RTO']],
  ['replaced', 'REPLACED', []],
  ['on its way, when the API allows no move', 'REPLACEMENT_SHIPPED', []],
] as const)('shows nothing for an order whose replacement is %s', (_, status, allowedMoves) => {
  standInApi()
  const { container } = show({ ...ON_ITS_WAY, status, allowedMoves: [...allowedMoves] })

  expect(container.textContent).toBe('')
})

it('marks the replacement delivered with the page status, asks for no cash, and loads the order again', async () => {
  const api = standInApi()
  api.answers('post', DELIVER, DELIVERED)
  show()

  await userEvent.click(button())
  const asked = screen.getByRole('alertdialog', {
    name: 'Mark the replacement of order PK2612-00042 as delivered?',
  })
  expect(
    within(asked).getByText(
      'Do this once the courier says that the replacement reached the shopper. The shopper gets an email that it was delivered on that day.',
    ),
  ).toBeTruthy()
  // The cash of an order in cash was collected with its sale, and a replacement brings none.
  expect(within(asked).queryByText(/cash/)).toBeNull()
  await userEvent.click(dialog().getByRole('button', { name: 'Mark the replacement as delivered' }))

  expect(await screen.findByText('The replacement is delivered.')).toBeTruthy()
  expect(api.calls.filter((call) => call === `POST ${PRESSED}`)).toHaveLength(1)
  expect(api.calls).not.toContain(`POST ${SALE}`)
  expect(api.sent).toEqual([{ from: 'REPLACEMENT_SHIPPED', deliveredOn: '2026-12-31' }])
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

it('says why it was refused, and loads the order again when it moved on', async () => {
  const api = standInApi()
  api.refuses('post', DELIVER, 'order_status_changed', 409)
  show()

  await userEvent.click(button())
  await userEvent.click(dialog().getByRole('button', { name: 'Mark the replacement as delivered' }))

  expect((await screen.findByRole('alert')).textContent).toContain(
    'Somebody changed this order since you looked.',
  )
  expect(refresh).toHaveBeenCalledOnce()
})

// W5 of docs/design/test/issue-455-day-of-delivery.md
it('asks the day of the replacement from the day on which it left, and sends the day given', async () => {
  const api = standInApi()
  api.answers('post', DELIVER, { ...DELIVERED, deliveredOn: '2026-12-29' })
  show()
  await userEvent.click(button())
  const field = dialog().getByLabelText<HTMLInputElement>('Delivered on')
  expect(field.value).toBe('2026-12-31')
  expect([field.min, field.max]).toEqual(['2026-12-29', '2026-12-31'])
  // A replacement has no days of a return, so the hint says none.
  expect(dialog().getByText('The day on which the courier delivered it, in India.')).toBeTruthy()

  await userEvent.clear(field)
  await userEvent.type(field, '2026-12-28')
  await userEvent.click(dialog().getByRole('button', { name: 'Mark the replacement as delivered' }))
  expect(
    dialog().getByText(
      'It left the shop on 29 December 2026, so it was delivered on that day or later.',
    ),
  ).toBeTruthy()
  expect(api.calls.filter((call) => call === `POST ${PRESSED}`)).toHaveLength(0)

  await userEvent.clear(field)
  await userEvent.type(field, '2026-12-29')
  await userEvent.click(dialog().getByRole('button', { name: 'Mark the replacement as delivered' }))
  await screen.findByText('The replacement is delivered.')
  expect(api.sent).toEqual([{ from: 'REPLACEMENT_SHIPPED', deliveredOn: '2026-12-29' }])
})
