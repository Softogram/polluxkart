import type { Route } from 'next'
import type { components } from './api/schema'
import { readableDate } from './dates'
import { daysOf } from './delivery'
import { formatPaise } from './format'

/** One order of the shopper, as it was placed, and where it stands (#135), with its payment and history (#136). */
export type ShownOrder = components['schemas']['OrderShownView']
export type OrderLine = ShownOrder['lines'][number]
export type OrderStep = ShownOrder['history'][number]
export type OrderStatus = ShownOrder['status']
export type PaymentStatus = ShownOrder['paymentStatus']
/** The parcel of an order that left the shop (#149), with the courier's page of it when the courier has one. */
export type Parcel = NonNullable<ShownOrder['shipment']>

/** One page of the shopper's orders, and one order in it (#136). */
export type OrderList = components['schemas']['OrderListView']
export type ListedOrder = OrderList['items'][number]

/** The page after "Place order". */
export const confirmationOf = (number: string): Route =>
  `/orders/${encodeURIComponent(number)}/confirmation` as Route

/**
 * The page that pays one order online (#138). It is the only page with Razorpay's script, and stands here and not in
 * payments.ts, so that a page that only leads to it brings nothing of the payment window.
 */
export const payPageOf = (number: string): Route =>
  `/orders/${encodeURIComponent(number)}/pay` as Route

/** The order's own page in the account, which its email leads to (#136). */
export const orderPageOf = (number: string): Route =>
  `/account/orders/${encodeURIComponent(number)}` as Route

/** A page of the list of orders. The first page has no number in its address. */
export const ordersPage = (page: number): Route =>
  page === 1 ? '/account/orders' : `/account/orders?page=${page}`

/** The parcel is still to come. */
export const ON_ITS_WAY: readonly OrderStatus[] = ['CONFIRMED', 'PACKED', 'SHIPPED']

/**
 * The statuses of an order that reached its shopper (#150): delivered, and with a return asked for or accepted, with
 * a refund or with a replacement (#403), whose own parcel is on its way or was delivered (#435). The courier took the
 * cash of an order in cash at the door, and its parcel was delivered.
 */
export const AT_ITS_SHOPPER: readonly OrderStatus[] = [
  'DELIVERED',
  'RETURN_REQUESTED',
  'RETURNED',
  'REPLACEMENT_DUE',
  'REPLACEMENT_SHIPPED',
  'REPLACED',
]

/**
 * The word of each status for its badge, and what it means for the shopper now. TypeScript refuses a status
 * without its words, so a status that a later ticket adds never shows as a code.
 */
export const STATUSES: Record<OrderStatus, { word: string; now: string }> = {
  PENDING_PAYMENT: {
    word: 'Waiting for payment',
    now: 'When your payment is through, we send you an email.',
  },
  CONFIRMED: { word: 'Confirmed', now: 'We are getting it ready.' },
  PACKED: { word: 'Packed', now: 'It is packed and leaves us soon.' },
  SHIPPED: { word: 'Shipped', now: 'It is on its way to you.' },
  DELIVERED: { word: 'Delivered', now: 'It was delivered.' },
  RTO: {
    word: 'Back with us',
    now: 'The courier could not deliver it and brought it back to us.',
  },
  RETURN_REQUESTED: {
    word: 'Return requested',
    now: 'You asked to return it, and we are looking at your request.',
  },
  RETURNED: { word: 'Returned', now: 'We have it back.' },
  // #403: the same item again at no charge, in place of a refund. #435 ships it, and marks it delivered.
  REPLACEMENT_DUE: {
    word: 'Replacement coming',
    now: 'We have your return, and we are sending you the same item again.',
  },
  REPLACEMENT_SHIPPED: {
    word: 'Replacement shipped',
    now: 'Your replacement is on its way to you, at no charge.',
  },
  REPLACED: { word: 'Replaced', now: 'Your replacement was delivered.' },
  CANCELLED: { word: 'Cancelled', now: 'This order is cancelled.' },
}

/**
 * What the order's page says first: where the order stands, and while the parcel is still to come, the days
 * that the checkout promised. Days and never a date, counted from the day of the order, so that the sentence is
 * still true on a page opened a week later.
 */
export function whereItStands(
  order: Pick<ShownOrder, 'status' | 'fewestDays' | 'mostDays'>,
): string {
  const { now } = STATUSES[order.status]
  if (!ON_ITS_WAY.includes(order.status)) return now
  return `${now} It comes in ${daysOf(order.fewestDays, order.mostDays)} from the day of the order.`
}

const ONLINE: Record<PaymentStatus, string> = {
  AWAITING: 'Online, not paid yet.',
  CAPTURED: 'Paid online.',
  // When its time to pay ran out, and when the shopper cancelled it before paying (#137).
  FAILED: 'Online, not paid.',
  // The database allows these two for cash only (orders_status_fits_payment), and says nothing online.
  COD_PENDING: 'Online.',
  COD_COLLECTED: 'Online.',
  REFUND_PENDING: 'Paid online. The refund has started.',
  REFUNDED: 'Paid online, and refunded.',
}

const IN_CASH: Record<PaymentStatus, string> = {
  COD_PENDING: 'Cash on Delivery.',
  COD_COLLECTED: 'Paid in cash on delivery.',
  // Only a returned order owes its cash (orders_cash_owed_when_returned), and #402 pays it back by hand (#401).
  REFUND_PENDING: 'Paid in cash. We pay it back to you, and get in touch to ask where to send it.',
  REFUNDED: 'Paid in cash, and refunded.',
  // The database allows these three online only (orders_status_fits_payment), and says nothing in cash.
  AWAITING: 'Cash on Delivery.',
  CAPTURED: 'Cash on Delivery.',
  FAILED: 'Cash on Delivery.',
}

/**
 * One sentence of how the order is paid, which asks for cash only while the parcel is still to come. Once it came, the
 * shopper paid the courier, whether or not the courier has paid the shop yet (#150). A parcel that came back asks for
 * nothing (#152).
 */
export function paymentOf(
  order: Pick<ShownOrder, 'status' | 'paymentMethod' | 'paymentStatus' | 'totalPaise'>,
): string {
  if (order.paymentMethod === 'ONLINE') return ONLINE[order.paymentStatus]
  if (order.paymentStatus === 'COD_PENDING' && ON_ITS_WAY.includes(order.status)) {
    return `Cash on Delivery: you pay ${formatPaise(order.totalPaise)} when the parcel comes.`
  }
  if (order.paymentStatus === 'COD_PENDING' && AT_ITS_SHOPPER.includes(order.status)) {
    return IN_CASH.COD_COLLECTED
  }
  // The courier brought it back, so nobody paid the courier (#152).
  if (order.paymentStatus === 'COD_PENDING' && order.status === 'RTO') {
    return 'Cash on Delivery: nothing to pay, the parcel came back.'
  }
  return IN_CASH[order.paymentStatus]
}

/**
 * That the shopper may still ask to return their delivered order, for what, and until when (#151): from the API's own
 * last day, which it names only while they may. Nothing before delivery, while a return waits, or after the window.
 */
export function returnUntil(order: Pick<ShownOrder, 'returnLastDay'>): string | null {
  if (!order.returnLastDay) return null
  return `If it arrived damaged, does not work or is not what you ordered, you can ask us to return it until ${readableDate(order.returnLastDay)}.`
}

/** One step of an order's history in words, by where it went, and by where it came from where that matters. */
export function stepOf({ from, to }: Pick<OrderStep, 'from' | 'to'>): string {
  if (from == null) return 'Placed'
  if (from === 'PENDING_PAYMENT' && to === 'CONFIRMED') return 'Paid'
  // A payment that came after the shop's own cancel brought the order back (#144).
  if (from === 'CANCELLED' && to === 'CONFIRMED') return 'Paid late, confirmed again'
  if (from === 'RETURN_REQUESTED' && to === 'DELIVERED') return 'Return not accepted'
  return STATUSES[to].word
}

/** What follows the first line of an order in the list: nothing for one line, "and 2 more products". */
export function moreLinesOf(lines: number): string {
  if (lines <= 1) return ''
  const more = lines - 1
  return more === 1 ? 'and 1 more product' : `and ${more} more products`
}

const DAY = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  timeZone: 'Asia/Kolkata',
})

/** Such as "22 December 2026", the day in India, wherever the page is made. */
export const dayOf = (instant: string): string => DAY.format(new Date(instant))

/**
 * The day of a step of an order's history: for a delivery, the day on which the courier delivered it, as the admin
 * gave it (#455), which may come before the day on which they recorded it; for every other step, the day in India of
 * its moment.
 */
export function stepDayOf(step: Pick<OrderStep, 'at' | 'deliveredOn'>): string {
  return step.deliveredOn ? readableDate(step.deliveredOn) : dayOf(step.at)
}

/** What the page says first: where the order stands, and never thanks for an order that is cancelled. */
export function headingOf({ status }: Pick<ShownOrder, 'status'>): string {
  switch (status) {
    case 'PENDING_PAYMENT':
      return 'Your order waits for its payment'
    case 'CANCELLED':
      return 'This order is cancelled'
    default:
      return 'Thank you, your order is placed'
  }
}

/**
 * Where the parcel is, as the shopper's and the admin's pages of the order say it (#149): on its way, delivered once
 * the order was (#150), or back with the shop (#152). The order's status decides, so that the page never says two things at once.
 * The parcel of a replacement (#435) is on its way until the order is replaced.
 */
export function parcelInWords(
  parcel: Pick<Parcel, 'courier' | 'trackingNumber'>,
  status: OrderStatus,
  replacement = false,
): string {
  if (replacement ? status === 'REPLACED' : AT_ITS_SHOPPER.includes(status)) {
    return `Delivered by ${parcel.courier}, tracking number ${parcel.trackingNumber}.`
  }
  if (status === 'RTO') {
    return `Came back with ${parcel.courier}, tracking number ${parcel.trackingNumber}.`
  }
  return `On its way with ${parcel.courier}, tracking number ${parcel.trackingNumber}.`
}
