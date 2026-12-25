// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { ShownOrder } from '@/lib/orders'
import '@/test/dialog'
import { SHIPPED, SHOWN, WAITING } from '@/test/orders'
import { OrderDetail } from './OrderDetail'

vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh: vi.fn() }) }))

afterEach(cleanup)

const show = (order: ShownOrder = SHOWN) => render(<OrderDetail order={order} />)
const standing = () => screen.getByRole('region', { name: /^Order / })
const steps = () =>
  within(screen.getByRole('region', { name: 'What happened' }))
    .getAllByRole('listitem')
    .map((step) => step.textContent)
const text = () => document.body.textContent ?? ''

// P9
it('says where an order in cash stands, when it comes and what to pay at the door', () => {
  show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Order PK2612-00042')
  expect([...standing().querySelectorAll('p')].map((line) => line.textContent)).toEqual([
    'We are getting it ready. It comes in 2 to 4 days from the day of the order.',
    // A quarter past midnight in India, while it is still the 22nd in London.
    'Placed on 23 December 2026',
    'Cash on Delivery: you pay ₹61,046.50 when the parcel comes.',
  ])
  expect(within(standing()).getByText('Confirmed')).toBeDefined()
  expect(steps()).toEqual(['Placed on 23 December 2026'])
})

it('says that an order paid online waits for its payment, and promises no days', () => {
  show(WAITING)

  expect(within(standing()).getByText('Waiting for payment')).toBeDefined()
  expect(standing().textContent).toContain('When your payment is through, we send you an email.')
  expect(standing().textContent).toContain('Online, not paid yet.')
  expect(standing().textContent).not.toContain('days')
})

// W5 of docs/design/test/issue-141-retry-payment.md
it('offers to pay an order that waits, with how it is paid, above "Buy again"', () => {
  show(WAITING)

  const pay = within(standing()).getByRole('link', { name: 'Pay now' })
  expect(pay.getAttribute('href')).toBe('/orders/PK2612-00043/pay')
  const lines = [...standing().querySelectorAll('p')].map((line) => line.textContent)
  expect(lines.slice(-2)).toEqual([
    'Online, not paid yet.',
    'Your order waits for its payment until 12:40 am.',
  ])
  expect(screen.getByRole('button', { name: 'Buy again' })).toBeDefined()
})

// W5
it.each(['BEING_CHECKED', 'TOO_LATE', 'ATTEMPTS_USED_UP'] as const)(
  'says why an order that waits cannot be paid now, and offers no payment: %s',
  (payNow) => {
    show({ ...WAITING, payNow })

    expect(screen.queryByRole('link', { name: 'Pay now' })).toBeNull()
    expect(standing().textContent).toContain(
      {
        BEING_CHECKED: 'Please do not pay again.',
        TOO_LATE: 'The time to pay for this order is over.',
        ATTEMPTS_USED_UP: 'tried too often',
      }[payNow],
    )
  },
)

// P10
it('lists every step of an order on its way, the oldest first, by its day in India', () => {
  show(SHIPPED)

  expect(within(standing()).getByText('Shipped')).toBeDefined()
  expect(standing().textContent).toContain(
    'It is on its way to you. It comes in 2 to 4 days from the day of the order.',
  )
  expect(steps()).toEqual([
    'Placed on 23 December 2026',
    'Packed on 24 December 2026',
    'Shipped on 25 December 2026',
  ])
})

it('names a payment online as a step of its own', () => {
  show({
    ...WAITING,
    status: 'CONFIRMED',
    paymentStatus: 'CAPTURED',
    payNow: 'NOT_WAITING',
    payBefore: null,
    history: [
      ...WAITING.history,
      { from: 'PENDING_PAYMENT', to: 'CONFIRMED', at: '2026-12-23T04:00:00Z' },
    ],
  })

  expect(steps()).toEqual(['Placed on 23 December 2026', 'Paid on 23 December 2026'])
  expect(standing().textContent).toContain('Paid online.')
})

// P11
it('says that a cancelled order is cancelled, and asks for no cash and promises no days', () => {
  show({
    ...SHOWN,
    status: 'CANCELLED',
    cancellable: false,
    history: [...SHOWN.history, { from: 'CONFIRMED', to: 'CANCELLED', at: '2026-12-23T10:00:00Z' }],
  })

  expect(within(standing()).getByText('Cancelled')).toBeDefined()
  expect([...standing().querySelectorAll('p')].map((line) => line.textContent)).toEqual([
    'This order is cancelled.',
    'Placed on 23 December 2026',
    'Cash on Delivery.',
  ])
  expect(steps()).toEqual(['Placed on 23 December 2026', 'Cancelled on 23 December 2026'])
})

it('says that a delivered order paid in cash is paid', () => {
  show({ ...SHIPPED, status: 'DELIVERED', paymentStatus: 'COD_COLLECTED' })

  expect(standing().textContent).toContain('It was delivered.')
  expect(standing().textContent).toContain('Paid in cash on delivery.')
  expect(standing().textContent).not.toContain('you pay')
})

// P12
it('shows the lines, the sums and the address as the confirmation page does, and links to no product', () => {
  show()

  const lines = within(screen.getByRole('region', { name: 'What you ordered' })).getAllByRole(
    'listitem',
  )
  expect(lines.map((line) => line.textContent)).toEqual([
    'SamsungGalaxy A56, Black, 128 GBQuantity 2 at ₹29,999 each₹59,998',
    'SpigenClear CaseQuantity 1 at ₹999.50 each₹999.50',
  ])
  const sums = within(screen.getByRole('region', { name: 'What it costs' }))
  expect(sums.getByText('Total').nextSibling?.textContent).toBe('₹61,046.50')
  expect(screen.getByRole('region', { name: 'Deliver to' }).textContent).toContain('Lucknow 226001')
  expect(screen.getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
    '/account/orders',
  ])
  expect(screen.getByRole('link', { name: 'All your orders' })).toBeDefined()
})

it('offers nothing that the shop does not do yet', () => {
  show(SHIPPED)

  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual(['Buy again'])
  for (const missing of ['Cancel', 'Invoice', 'Return', 'Pay now'])
    expect(text()).not.toContain(missing)
})

// W6 of docs/design/test/issue-149-pack-and-ship.md
it("shows the parcel of a shipped order, and opens the courier's page of it in a new tab", () => {
  show(SHIPPED)

  const parcel = within(screen.getByRole('region', { name: 'The parcel' }))
  expect(parcel.getByText('On its way with Swift Couriers, tracking number AWB 123.')).toBeDefined()
  const follow = parcel.getByRole('link', { name: 'Follow your parcel (opens in a new tab)' })
  expect(follow.getAttribute('href')).toBe('https://courier.example/track/AWB%20123')
  expect(follow.getAttribute('target')).toBe('_blank')
  expect(follow.getAttribute('rel')).toBe('noopener noreferrer')
  // Right under "Buy again", above what happened.
  expect(screen.getByRole('region', { name: 'The parcel' }).previousElementSibling).toBe(
    screen.getByRole('button', { name: 'Buy again' }).closest('div'),
  )
})

it('shows no link for a courier without a tracking page, and no parcel before it left', () => {
  show({ ...SHIPPED, shipment: { ...SHIPPED.shipment!, trackingLink: null } })

  expect(text()).toContain('On its way with Swift Couriers, tracking number AWB 123.')
  expect(screen.queryByRole('link', { name: /Follow your parcel/ })).toBeNull()
  cleanup()
  show(SHOWN)
  expect(screen.queryByRole('region', { name: 'The parcel' })).toBeNull()
})

// P1 of docs/design/test/issue-356-buy-again.md
it.each([
  ['a confirmed order', SHOWN],
  ['an order waiting for its payment', WAITING],
  ['a shipped order', SHIPPED],
  ['a cancelled order', { ...SHOWN, status: 'CANCELLED', cancellable: false } satisfies ShownOrder],
])('offers to buy %s again, right under where it stands', (_, order) => {
  show(order)

  const button = screen.getByRole('button', { name: 'Buy again' })
  expect(button.closest('div')?.previousElementSibling).toBe(standing())
  expect(within(button.closest('div')!).getByRole('status').textContent).toBe('')
})

// W1 of docs/design/test/issue-137-shopper-cancels-before-packing.md
it.each([
  ['a confirmed order', SHOWN],
  ['an order waiting for its payment', WAITING],
])('offers to cancel %s, under "Buy again"', (_, order) => {
  show(order)

  const cancel = screen.getByRole('button', { name: 'Cancel order' })
  const buyAgain = screen.getByRole('button', { name: 'Buy again' }).closest('div')
  expect(cancel.closest('div')?.previousElementSibling).toBe(buyAgain)
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Buy again',
    'Cancel order',
  ])
})

it.each([
  ['a shipped order', SHIPPED],
  ['a cancelled order', { ...SHOWN, status: 'CANCELLED', cancellable: false } satisfies ShownOrder],
  [
    'an order whose payment is being checked',
    { ...WAITING, payNow: 'BEING_CHECKED', cancellable: false } satisfies ShownOrder,
  ],
])('offers no cancel for %s, because the API says so', (_, order) => {
  show(order)

  expect(screen.queryByRole('button', { name: 'Cancel order' })).toBeNull()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(text()).not.toContain('Cancelling needs JavaScript')
})

it('shows what a shopper or an admin typed as text, never as markup', () => {
  const typed = '<img src=x onerror="alert(1)">'
  show({
    ...SHOWN,
    lines: [{ ...SHOWN.lines[0]!, name: typed }],
    deliverTo: { ...SHOWN.deliverTo, name: typed },
  })

  expect(document.querySelector('img[src="x"]')).toBeNull()
  expect(text()).toContain(typed)
})
