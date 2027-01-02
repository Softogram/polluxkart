import { expect, it } from 'vitest'
import type { OrderStatus, PaymentStatus } from '@/lib/orders'
import { barsOf, hasOtherSteps, MAY, nextStepOf } from './steps'
import type { AdminOrder } from '../words'

type Order = Pick<AdminOrder, 'status' | 'allowedMoves' | 'mayRecordCash' | 'mayRecordPayback'>

const order = (
  status: OrderStatus,
  allowedMoves: Order['allowedMoves'],
  more: Partial<Order> = {},
): Order => ({
  status,
  allowedMoves,
  mayRecordCash: false,
  mayRecordPayback: false,
  ...more,
})

// N1 of docs/design/test/issue-424-admin-orders-look.md
it.each<[string, Order, string | null]>([
  ['a confirmed order', order('CONFIRMED', ['PACKED', 'CANCELLED']), 'Pack it'],
  [
    'a packed order',
    order('PACKED', ['SHIPPED', 'CANCELLED']),
    'Give it to the courier, and ship it',
  ],
  [
    'a shipped order',
    order('SHIPPED', ['DELIVERED', 'RTO']),
    'Mark it as delivered, once the courier says so',
  ],
  [
    'a replacement to ship',
    order('REPLACEMENT_DUE', ['REPLACEMENT_SHIPPED']),
    'Ship the replacement',
  ],
  [
    'a replacement on its way',
    order('REPLACEMENT_SHIPPED', ['REPLACED']),
    'Mark the replacement as delivered',
  ],
  [
    'a delivered order whose cash has not come',
    order('DELIVERED', ['RETURN_REQUESTED'], { mayRecordCash: true }),
    'Record the cash from the courier',
  ],
  [
    'a return of an order in cash, whose cash comes first',
    order('RETURN_REQUESTED', ['DELIVERED'], { mayRecordCash: true }),
    'Record the cash from the courier',
  ],
  [
    'a return asked for',
    order('RETURN_REQUESTED', ['RETURNED', 'REPLACEMENT_DUE', 'DELIVERED']),
    'Decide about the return',
  ],
  [
    'a return with a replacement only',
    order('RETURN_REQUESTED', ['REPLACEMENT_DUE']),
    'Decide about the return',
  ],
  [
    'a returned order whose cash is owed',
    order('RETURNED', [], { mayRecordPayback: true }),
    'Pay the cash back to the shopper',
  ],
  ['an order that waits for its payment', order('PENDING_PAYMENT', ['CANCELLED']), null],
  ['a delivered order, all done', order('DELIVERED', ['RETURN_REQUESTED']), null],
  ['a cancelled order', order('CANCELLED', []), null],
  ['a parcel that came back', order('RTO', []), null],
  // The API names a move, but not from where the order stands: nothing to deliver.
  ['a delivered order that may go back to delivered', order('DELIVERED', ['DELIVERED']), null],
])('says the next step of %s', (_, given, title) => {
  expect(nextStepOf(given)?.title ?? null).toBe(title)
})

it('has a sentence of what happens for every step', () => {
  const steps = [
    order('CONFIRMED', ['PACKED']),
    order('PACKED', ['SHIPPED']),
    order('SHIPPED', ['DELIVERED']),
    order('REPLACEMENT_DUE', ['REPLACEMENT_SHIPPED']),
    order('REPLACEMENT_SHIPPED', ['REPLACED']),
    order('DELIVERED', [], { mayRecordCash: true }),
    order('RETURN_REQUESTED', ['RETURNED']),
    order('RETURNED', [], { mayRecordPayback: true }),
  ].map((given) => nextStepOf(given)!)
  expect(new Set(steps.map(({ title }) => title)).size).toBe(8)
  for (const { what } of steps) expect(what).toMatch(/^[A-Z].*\.$/)
  expect(JSON.stringify(steps)).not.toMatch(/—/)
})

// W9 of docs/design/test/issue-454-packing-slip.md
it.each<[string, Order, boolean]>([
  ['a confirmed order', order('CONFIRMED', ['PACKED', 'CANCELLED']), true],
  ['a packed order', order('PACKED', ['SHIPPED', 'CANCELLED']), true],
  ['a replacement to ship', order('REPLACEMENT_DUE', ['REPLACEMENT_SHIPPED']), true],
  ['a shipped order', order('SHIPPED', ['DELIVERED', 'RTO']), false],
  ['a replacement on its way', order('REPLACEMENT_SHIPPED', ['REPLACED']), false],
  ['an order that waits for its payment', order('PENDING_PAYMENT', ['CANCELLED']), false],
  ['a cancelled order', order('CANCELLED', []), false],
  ['a delivered order', order('DELIVERED', ['RETURN_REQUESTED'], { mayRecordCash: true }), false],
  [
    'a return asked for',
    order('RETURN_REQUESTED', ['RETURNED', 'REPLACEMENT_DUE', 'DELIVERED']),
    false,
  ],
])('offers the packing slip of %s only while a parcel is made up', (_, given, offered) => {
  expect(MAY.printSlip(given)).toBe(offered)
})

// N2
it('names the other steps only while one is allowed', () => {
  expect(hasOtherSteps(order('SHIPPED', ['DELIVERED', 'RTO']))).toBe(true)
  expect(hasOtherSteps(order('DELIVERED', ['RETURN_REQUESTED']))).toBe(true)
  expect(hasOtherSteps(order('RETURN_REQUESTED', ['RETURNED', 'DELIVERED']))).toBe(true)
  expect(hasOtherSteps(order('CONFIRMED', ['PACKED', 'CANCELLED']))).toBe(false)
  // A parcel comes back only from shipped, and a return is declined only while it waits.
  expect(hasOtherSteps(order('PACKED', ['RTO', 'DELIVERED']))).toBe(false)
  expect(MAY.cancel(order('PACKED', ['SHIPPED', 'CANCELLED']))).toBe(true)
})

const bars = (status: OrderStatus, paymentStatus: PaymentStatus, cash = false) =>
  barsOf({ status, paymentStatus, paymentMethod: cash ? 'CASH_ON_DELIVERY' : 'ONLINE' })?.map(
    ({ name, state }) => `${name} ${state}`,
  ) ?? null

// N3
it.each<[OrderStatus, PaymentStatus, boolean, string[] | null]>([
  [
    'PENDING_PAYMENT',
    'AWAITING',
    false,
    ['Placed done', 'Paid next', 'Packed to come', 'Shipped to come', 'Delivered to come'],
  ],
  [
    'CONFIRMED',
    'CAPTURED',
    false,
    ['Placed done', 'Paid done', 'Packed next', 'Shipped to come', 'Delivered to come'],
  ],
  [
    'SHIPPED',
    'CAPTURED',
    false,
    ['Placed done', 'Paid done', 'Packed done', 'Shipped done', 'Delivered next'],
  ],
  [
    'REPLACED',
    'CAPTURED',
    false,
    ['Placed done', 'Paid done', 'Packed done', 'Shipped done', 'Delivered done'],
  ],
  [
    'RETURNED',
    'REFUNDED',
    false,
    ['Placed done', 'Paid done', 'Packed done', 'Shipped done', 'Delivered done'],
  ],
  [
    'CONFIRMED',
    'COD_PENDING',
    true,
    ['Placed done', 'Packed next', 'Shipped to come', 'Delivered to come', 'Paid to come'],
  ],
  [
    'PACKED',
    'COD_PENDING',
    true,
    ['Placed done', 'Packed done', 'Shipped next', 'Delivered to come', 'Paid to come'],
  ],
  [
    'DELIVERED',
    'COD_PENDING',
    true,
    ['Placed done', 'Packed done', 'Shipped done', 'Delivered done', 'Paid next'],
  ],
  [
    'DELIVERED',
    'COD_COLLECTED',
    true,
    ['Placed done', 'Packed done', 'Shipped done', 'Delivered done', 'Paid done'],
  ],
  ['CANCELLED', 'REFUNDED', false, null],
  ['RTO', 'COD_PENDING', true, null],
])('draws the way of an order %s, %s', (status, payment, cash, expected) => {
  expect(bars(status, payment, cash)).toEqual(expected)
})
