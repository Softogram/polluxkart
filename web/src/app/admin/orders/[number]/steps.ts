import { AT_ITS_SHOPPER, type OrderStatus, type PaymentStatus } from '@/lib/orders'
import type { AdminOrder } from '../words'

/*
 * What an admin may do to an order now, and what to do next (#424). Each button of the page of an order shows itself
 * by one of these, and the box "Next step" takes its title from the same, so that the two can never disagree. The
 * API decides everything: these only read what it allows.
 */

type Order = Pick<AdminOrder, 'status' | 'allowedMoves' | 'mayRecordCash' | 'mayRecordPayback'>

/** Whether the API allows each step now, for the sale or for its replacement (#435). */
export const MAY = {
  pack: (order: Pick<Order, 'allowedMoves'>) => order.allowedMoves.includes('PACKED'),
  ship: (order: Pick<Order, 'allowedMoves'>, replacement = false) =>
    order.allowedMoves.includes(replacement ? 'REPLACEMENT_SHIPPED' : 'SHIPPED'),
  deliver: (order: Pick<Order, 'status' | 'allowedMoves'>, replacement = false) =>
    replacement
      ? order.status === 'REPLACEMENT_SHIPPED' && order.allowedMoves.includes('REPLACED')
      : order.status === 'SHIPPED' && order.allowedMoves.includes('DELIVERED'),
  recordCash: (order: Pick<Order, 'mayRecordCash'>) => order.mayRecordCash,
  acceptReturn: (order: Pick<Order, 'status' | 'allowedMoves'>, replacement = false) =>
    order.status === 'RETURN_REQUESTED' &&
    order.allowedMoves.includes(replacement ? 'REPLACEMENT_DUE' : 'RETURNED'),
  recordPayback: (order: Pick<Order, 'mayRecordPayback'>) => order.mayRecordPayback,
  sendBack: (order: Pick<Order, 'status' | 'allowedMoves'>) =>
    order.status === 'SHIPPED' && order.allowedMoves.includes('RTO'),
  askReturn: (order: Pick<Order, 'allowedMoves'>) =>
    order.allowedMoves.includes('RETURN_REQUESTED'),
  declineReturn: (order: Pick<Order, 'status' | 'allowedMoves'>) =>
    order.status === 'RETURN_REQUESTED' && order.allowedMoves.includes('DELIVERED'),
  cancel: (order: Pick<Order, 'allowedMoves'>) => order.allowedMoves.includes('CANCELLED'),
  /** While a parcel is made up: packing, shipping, or shipping the replacement (#454). */
  printSlip: (order: Pick<Order, 'allowedMoves'>): boolean =>
    MAY.pack(order) || MAY.ship(order) || MAY.ship(order, true),
}

export interface NextStep {
  /** What to do, in a few words. */
  title: string
  /** What happens then, or what comes first. */
  what: string
}

/**
 * The one step that moves the order on, in the order of its way: packing, shipping, delivering, the replacement, the
 * cash from the courier, the return and the cash paid back. Nothing when no step moves it on, such as a cancelled
 * order, or one that waits for the shopper's payment.
 */
export function nextStepOf(order: Order): NextStep | null {
  if (MAY.pack(order))
    return {
      title: 'Pack it',
      what: 'Pack what was ordered, then mark it as packed. The shopper can no longer cancel it then.',
    }
  if (MAY.ship(order))
    return {
      title: 'Give it to the courier, and ship it',
      what: 'Its GST invoice is issued then, and the shopper gets an email with the tracking link.',
    }
  if (MAY.deliver(order))
    return {
      title: 'Mark it as delivered, once the courier says so',
      what: 'The shopper gets an email that it was delivered.',
    }
  if (MAY.ship(order, true))
    return {
      title: 'Ship the replacement',
      what: 'Its delivery challan is issued then, and the shopper gets an email with the tracking link.',
    }
  if (MAY.deliver(order, true))
    return {
      title: 'Mark the replacement as delivered',
      what: 'Do this once the courier says that the replacement reached the shopper.',
    }
  if (MAY.recordCash(order))
    return {
      title: 'Record the cash from the courier',
      what: 'Once the courier has paid the shop for this order. It is recorded once, with your name.',
    }
  if (MAY.acceptReturn(order) || MAY.acceptReturn(order, true))
    return {
      title: 'Decide about the return',
      what: 'Accept it once the parcel came back and you checked it, or decline it below.',
    }
  if (MAY.recordPayback(order))
    return {
      title: 'Pay the cash back to the shopper',
      what: "Send it from the shop's bank first, then record it here, once.",
    }
  return null
}

/** Whether any step other than these that move the order on, or its cancel, is allowed now. */
export const hasOtherSteps = (order: Order) =>
  MAY.sendBack(order) || MAY.askReturn(order) || MAY.declineReturn(order)

export interface Bar {
  name: string
  state: 'done' | 'next' | 'to come'
}

/** The payments of which the shop has the money, or had it and gives it back. */
const PAID: readonly PaymentStatus[] = ['CAPTURED', 'COD_COLLECTED', 'REFUND_PENDING', 'REFUNDED']
const PACKED: readonly OrderStatus[] = ['PACKED', 'SHIPPED', 'RTO', ...AT_ITS_SHOPPER]
const SHIPPED: readonly OrderStatus[] = ['SHIPPED', 'RTO', ...AT_ITS_SHOPPER]

/**
 * The way of an order as five bars: placed, paid, packed, shipped and delivered. An order in cash is paid at the
 * door, so its bars end with paid. A cancelled order and one that came back left the way, and have none: the status
 * says where they stand.
 */
export function barsOf(
  order: Pick<AdminOrder, 'status' | 'paymentMethod' | 'paymentStatus'>,
): Bar[] | null {
  if (order.status === 'CANCELLED' || order.status === 'RTO') return null
  const done: Record<string, boolean> = {
    Placed: true,
    Paid: PAID.includes(order.paymentStatus),
    Packed: PACKED.includes(order.status),
    Shipped: SHIPPED.includes(order.status),
    Delivered: AT_ITS_SHOPPER.includes(order.status),
  }
  const names =
    order.paymentMethod === 'CASH_ON_DELIVERY'
      ? ['Placed', 'Packed', 'Shipped', 'Delivered', 'Paid']
      : ['Placed', 'Paid', 'Packed', 'Shipped', 'Delivered']
  const next = names.find((name) => !done[name])
  return names.map((name) => ({
    name,
    state: done[name] ? 'done' : name === next ? 'next' : 'to come',
  }))
}
