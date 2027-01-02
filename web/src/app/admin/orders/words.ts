import type { Route } from 'next'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import type { CancelReason } from '@/lib/admin-cancel'
import type { ReturnReason } from '@/lib/admin-return'
import type { Courier, ShipRequest } from '@/lib/admin-ship'
import type { components } from '@/lib/api/schema'
import { readableDate, readableDay, readableMoment } from '@/lib/dates'
import { formatPaise, readableEwayBill } from '@/lib/format'
import {
  AT_ITS_SHOPPER,
  ON_ITS_WAY,
  STATUSES,
  type OrderStatus,
  type PaymentStatus,
} from '@/lib/orders'

/** One order with everything to pack it, for admins (#147), and one move of it with who made it. */
export type AdminOrder = components['schemas']['AdminOrderView']
export type AdminStep = AdminOrder['history'][number]
/** One correction of a parcel's tracking number, with both numbers, who made it and when (#453). */
export type AdminTrackingCorrection = AdminOrder['trackingCorrections'][number]

/** One attempt to pay an order online, and what was wrong with a payment of it (#139). */
export type AdminAttempt = AdminOrder['payments'][number]
export type Mismatch = NonNullable<AdminAttempt['mismatch']>
/** One refund of an attempt's money (#145). */
export type AdminRefund = AdminOrder['refunds'][number]

/** One page of the orders that match, and one order in it, which names no person. */
export type AdminOrderList = components['schemas']['AdminOrderListView']
export type AdminListedOrder = AdminOrderList['items'][number]

export type PaymentMethod = AdminOrder['paymentMethod']
export type Sort = 'NEWEST' | 'OLDEST'

/** Every filter of the list, with the value that it has anyway, as `filtersIn` takes them. */
export const KNOWN = {
  number: '',
  status: '',
  paymentMethod: '',
  paymentStatus: '',
  shopper: '',
  from: '',
  to: '',
  sort: 'NEWEST',
  page: '1',
}

/** The ways to pay, in the words of the checkout. */
export const WAYS: Record<PaymentMethod, string> = {
  ONLINE: 'Online',
  CASH_ON_DELIVERY: 'Cash on Delivery',
}

/** The filter "Payment": where the money is, without the way. */
export const PAYMENTS: Record<PaymentStatus, string> = {
  AWAITING: 'Not paid yet',
  CAPTURED: 'Paid online',
  FAILED: 'The payment failed',
  COD_PENDING: 'Cash to collect',
  COD_COLLECTED: 'Cash collected',
  REFUND_PENDING: 'The refund has started',
  REFUNDED: 'Refunded',
}

export const SORTS: Record<Sort, string> = {
  NEWEST: 'The newest first',
  OLDEST: 'The oldest first',
}

const ONLINE: Record<PaymentStatus, string> = {
  AWAITING: 'Online, not paid yet',
  CAPTURED: 'Paid online',
  FAILED: 'Online, the payment failed',
  // The database allows these two for cash only (orders_status_fits_payment), and says nothing online.
  COD_PENDING: 'Online',
  COD_COLLECTED: 'Online',
  REFUND_PENDING: 'Paid online, the refund has started',
  REFUNDED: 'Paid online, and refunded',
}

const IN_CASH: Record<PaymentStatus, string> = {
  COD_PENDING: 'Cash on Delivery, nothing collected',
  COD_COLLECTED: 'Cash on Delivery, collected',
  // Only a returned order owes its cash (orders_cash_owed_when_returned), and #402 pays it back by hand (#401).
  REFUND_PENDING: 'Paid in cash, owed back to the shopper',
  // Only with its payback recorded (orders_cash_paid_back_as_recorded, #402).
  REFUNDED: 'Paid in cash, and paid back to the shopper',
  // The database allows these three online only (orders_status_fits_payment), and says nothing in cash.
  AWAITING: 'Cash on Delivery',
  CAPTURED: 'Cash on Delivery',
  FAILED: 'Cash on Delivery',
}

/**
 * How an order is paid, for whoever packs it: the cash to collect only while the parcel is still to come, so
 * that a cancelled order never asks for cash. Once the order reached its shopper, the cash is to come from the courier
 * until an admin records it (#150). A parcel that came back was never paid for (#152).
 */
export function paymentInWords(order: {
  status: OrderStatus
  paymentMethod: PaymentMethod
  paymentStatus: PaymentStatus
  totalPaise: number
}): string {
  if (order.paymentMethod === 'ONLINE') return ONLINE[order.paymentStatus]
  if (order.paymentStatus === 'COD_PENDING' && ON_ITS_WAY.includes(order.status)) {
    return `Cash on Delivery, ${formatPaise(order.totalPaise)} to collect`
  }
  if (order.paymentStatus === 'COD_PENDING' && AT_ITS_SHOPPER.includes(order.status)) {
    return `Cash on Delivery, ${formatPaise(order.totalPaise)} to come from the courier`
  }
  if (order.paymentStatus === 'COD_PENDING' && order.status === 'RTO') {
    return 'Cash on Delivery, nothing to collect: the parcel came back.'
  }
  return IN_CASH[order.paymentStatus]
}

/**
 * What came back of one line of an order whose parcel came back (#152), or whose return was accepted (#401): the
 * units that passed the shop's check and went back on sale, and those written off.
 */
export function cameBackInWords({
  unitsBack,
  unitsWrittenOff,
}: {
  unitsBack: number
  unitsWrittenOff: number
}): string {
  if (unitsWrittenOff === 0) return `${unitsBack} back on sale`
  if (unitsBack === 0) return `None back on sale, ${unitsWrittenOff} written off`
  return `${unitsBack} back on sale, ${unitsWrittenOff} written off`
}

/** The invoice's number, and the credit note that took it back, if one did (#152). */
export function invoiceInWords(invoice: string, creditNote: string | null | undefined): string {
  return creditNote ? `${invoice}, taken back by ${creditNote}` : invoice
}

/** Where an attempt to pay stands, for whoever compares it with Razorpay's dashboard. */
export const ATTEMPTS: Record<AdminAttempt['status'], string> = {
  CREATING: 'Being started at Razorpay',
  CREATED: 'Started, and not paid',
  NOT_CREATED: 'Could not be started at Razorpay',
  AUTHORIZED: 'Paid by the shopper, and not yet taken by Razorpay',
  CAPTURED: 'Paid',
  MISMATCHED: 'A payment that does not fit this order',
}

/** Where a refund stands, for whoever compares it with Razorpay's dashboard (#145). */
export const REFUNDS: Record<AdminRefund['status'], string> = {
  REQUESTED: 'Being asked of Razorpay',
  PENDING: 'Made by Razorpay, and on its way to the shopper',
  PROCESSED: 'Sent back to the shopper',
  FAILED: 'Failed at Razorpay: give it back in its dashboard',
  REFUSED: 'Refused by Razorpay: give it back in its dashboard',
}

/** Why money went back, as the reason that came with the refund. */
export const REFUND_REASONS: Record<AdminRefund['reason'], string> = {
  CANCELLED: 'the order was cancelled',
  SENT_BACK: 'the courier brought the parcel back',
  RETURNED: 'the shopper returned it',
  PAID_LATE: 'the payment came too late',
  PAID_TWICE: 'the order was paid twice',
}

/**
 * Why an admin cancels an order (#153), as the dialog lists them and the history shows them. The shopper is told the
 * reason in their own words by email, and suspected fraud only as an order that the shop could not confirm.
 */
export const CANCEL_REASONS: Record<CancelReason, string> = {
  OUT_OF_STOCK: 'Out of stock, or damaged',
  SHOPPER_ASKED: 'The shopper asked for it',
  ADDRESS_NOT_REACHABLE: 'No courier reaches the address',
  SUSPECTED_FRAUD: 'It looks like fraud',
  OTHER: 'Another reason',
}

/** Why the shopper asks to return an order (#151): the owner's three reasons, as the dialog lists them. */
export const RETURN_REASONS: Record<ReturnReason, string> = {
  DAMAGED: 'It arrived damaged',
  FAULTY: 'It does not work',
  WRONG_ITEM: 'It is not what was ordered',
}

/**
 * Where a delivered order stands with its return (#151), from the API's own answer: until when a return may be asked
 * for, or that the time ended, and once one is asked for, when and why. Nothing for an order at any other status.
 */
export function returnInWords(
  order: Pick<AdminOrder, 'status' | 'returnLastDay' | 'returnWindowOpen' | 'returnAsked'>,
): string | null {
  // The API names the return asked for only while the order waits for it.
  if (order.returnAsked) {
    const { askedAt, reason } = order.returnAsked
    return `Asked for on ${readableDay(askedAt)}: ${RETURN_REASONS[reason]}.`
  }
  // #403: accepted with a replacement of the same item, which #435 ships and marks delivered.
  if (order.status === 'REPLACEMENT_DUE')
    return 'Accepted with a replacement of the same item at no charge. It is held in stock, and waits to be shipped.'
  if (order.status === 'REPLACEMENT_SHIPPED')
    return 'Accepted with a replacement of the same item at no charge, which is on its way to the shopper.'
  if (order.status === 'REPLACED')
    return 'Accepted with a replacement of the same item at no charge, which was delivered.'
  if (order.status !== 'DELIVERED' || !order.returnLastDay) return null
  const day = readableDate(order.returnLastDay)
  return order.returnWindowOpen
    ? `A return may be asked for until ${day}.`
    : `The time to ask for a return ended on ${day}.`
}

/** What was wrong with a payment: what Razorpay took, beside what the order costs. */
export function mismatchInWords(mismatch: Mismatch, amountPaise: number): string {
  const taken = amountIn(mismatch.currency, mismatch.takenPaise)
  switch (mismatch.kind) {
    case 'AMOUNT':
    case 'CURRENCY':
      return `Razorpay has a payment of ${taken}, and this order costs ${formatPaise(amountPaise)}.`
    case 'ORDER':
      return `Razorpay says that this payment of ${taken} is for something else.`
    case 'REFUNDED':
      return `Razorpay gave the ${taken} of this payment back.`
  }
}

/** An amount in the smallest unit of any currency, as Razorpay has it. Rupees look as everywhere in the shop. */
function amountIn(currency: string, smallest: number): string {
  if (currency === 'INR') return formatPaise(smallest)
  const format = new Intl.NumberFormat('en-IN', { style: 'currency', currency })
  return format.format(smallest / 10 ** (format.resolvedOptions().maximumFractionDigits ?? 2))
}

/**
 * Who made a move: the shopper, an admin by name, or the shop itself. An admin whose account was deleted is not
 * in the names.
 */
export function moverOf(step: Pick<AdminStep, 'by' | 'byId'>, names: ReadonlyMap<string, string>) {
  if (step.by === 'SHOPPER') return 'by the shopper'
  if (step.by === 'SYSTEM') return 'by the shop'
  const name = step.byId ? names.get(step.byId) : undefined
  return name ? `by ${name}` : 'by an admin whose account was deleted'
}

/** One line of "What happened": a move of the order, or a correction of a parcel's tracking number (#453). */
export type Happening =
  | { at: string; step: AdminStep; correction?: never }
  | { at: string; correction: AdminTrackingCorrection; step?: never }

/**
 * The moves of an order and the corrections of its tracking numbers, in the order in which they were made. A
 * correction made in the same moment as a move comes after it, since a parcel is corrected only once it left.
 */
export function happeningsOf(
  order: Pick<AdminOrder, 'history' | 'trackingCorrections'>,
): Happening[] {
  const all: Happening[] = [
    ...order.history.map((step) => ({ at: step.at, step })),
    ...order.trackingCorrections.map((correction) => ({ at: correction.at, correction })),
  ]
  // The sort keeps the order of two with the same moment: the moves first, each list in its own order.
  return all.sort((one, other) => Date.parse(one.at) - Date.parse(other.at))
}

/** "Tracking number corrected", or of the replacement's parcel, as "What happened" names a correction (#453). */
export function correctedInWords(correction: Pick<AdminTrackingCorrection, 'parcel'>): string {
  return correction.parcel === 'REPLACEMENT'
    ? "Replacement's tracking number corrected"
    : 'Tracking number corrected'
}

/** Who recorded the cash of an order, and when (#150). */
export type CashCollection = NonNullable<AdminOrder['cashCollection']>

/** "Recorded by Asha, 27 December 2026, 3:30 PM.", for the cash that the courier paid the shop. */
export function cashInWords(cash: CashCollection, names: ReadonlyMap<string, string>): string {
  const name = names.get(cash.collectedBy)
  const by = name ? `by ${name}` : 'by an admin whose account was deleted'
  return `Recorded ${by}, ${readableMoment(cash.collectedAt)}.`
}

/** What the shop paid back of an order's cash, how, where and the bank's reference (#402). */
export type CashPayback = NonNullable<AdminOrder['cashPayback']>

const PAID_BACK: Record<CashPayback['way'], string> = {
  UPI: 'by UPI',
  BANK_TRANSFER: 'by bank transfer',
}

/**
 * "Paid back ₹29,999 by UPI to name@bank, reference 412345678901.", and once the shopper deleted the account, without
 * where it went and with why.
 */
export function paybackInWords(payback: CashPayback): string {
  const sent = `Paid back ${formatPaise(payback.amountPaise)} ${PAID_BACK[payback.way]}`
  if (payback.forgottenAt) {
    return `${sent}, reference ${payback.reference}. Where it went was forgotten when the shopper deleted the account.`
  }
  const to =
    payback.way === 'UPI'
      ? (payback.upiId ?? '')
      : `account ${payback.accountNumber ?? ''}, IFSC ${payback.ifsc ?? ''}`
  return `${sent} to ${to}, reference ${payback.reference}.`
}

/** "Recorded by Asha, 29 December 2026, 3:30 PM.", for the cash paid back. */
export function paidBackBy(payback: CashPayback, names: ReadonlyMap<string, string>): string {
  const name = names.get(payback.paidBackBy)
  const by = name ? `by ${name}` : 'by an admin whose account was deleted'
  return `Recorded ${by}, ${readableMoment(payback.paidBackAt)}.`
}

/** The page of one order. */
export const orderPage = (number: string): Route =>
  `/admin/orders/${encodeURIComponent(number)}` as Route

/** The orders of one account. */
export const ordersOf = (shopper: string): Route =>
  `/admin/orders?${new URLSearchParams({ shopper })}` as Route

/** Confirmed orders, the oldest first: an order is confirmed once it is paid, or at once in cash. */
export const TO_PACK = '/admin/orders?sort=OLDEST&status=CONFIRMED' as Route

/** The same list with another value of one filter, or without it. A new filter begins at the first page. */
export function pageWith(filters: URLSearchParams, name: string, value?: string): Route {
  const others = [...filters].filter(
    ([other]) => other !== name && (name === 'page' || other !== 'page'),
  )
  const kept: [string, string][] =
    value === undefined || value === KNOWN[name as keyof typeof KNOWN]
      ? others
      : [...others, [name, value]]
  // Sorted by name, as filtersIn gives them, so that one list has one address.
  const address = new URLSearchParams(kept.toSorted(([one], [other]) => (one < other ? -1 : 1)))
  return address.size === 0 ? '/admin/orders' : `/admin/orders?${address}`
}

/**
 * Each filter in words, with the list without it.
 *
 * @param owner the name of the account whose orders these are, or null for one that was deleted
 */
export function inWords(filters: URLSearchParams, owner: string | null): ChosenFilter[] {
  const words: Record<string, (value: string) => string> = {
    number: (number) => `Number with ${number}`,
    status: (status) => `Status: ${STATUSES[status as OrderStatus]?.word ?? status}`,
    paymentMethod: (way) => `Way to pay: ${WAYS[way as PaymentMethod] ?? way}`,
    paymentStatus: (payment) => `Payment: ${PAYMENTS[payment as PaymentStatus] ?? payment}`,
    shopper: () => `The orders of ${owner ?? 'an account that was deleted'}`,
    from: (day) => `From ${dayInWords(day)}`,
    to: (day) => `Until ${dayInWords(day)}`,
    sort: (sort) => SORTS[sort as Sort] ?? sort,
    page: (page) => `Page ${page}`,
  }
  return Object.entries(words).flatMap(([name, textOf]) => {
    const value = filters.get(name)
    return value === null ? [] : { text: textOf(value), without: pageWith(filters, name) }
  })
}

/** A day of the address, such as 2026-12-22, as "22 December 2026". Noon in India is that day everywhere. */
function dayInWords(day: string): string {
  return /^\d{4}-\d{2}-\d{2}$/.test(day) ? readableDay(`${day}T12:00:00+05:30`) : day
}

/**
 * A shipping that began and did not finish (#149), as the admin's page says it, with the name of its courier, and its
 * e-way bill when it has one (#431). Only for the server, as {@link readableMoment}.
 */
export function unfinishedShipping(
  request: ShipRequest,
  couriers: readonly Courier[],
  replacement = false,
): string {
  const courier = couriers.find(({ id }) => id === request.courierId)?.name ?? 'its courier'
  const what = replacement ? 'Shipping of the replacement' : 'Shipping'
  const paper = replacement ? 'delivery challan' : 'invoice'
  const ewayBill = request.ewayBillNumber
    ? `, e-way bill ${readableEwayBill(request.ewayBillNumber)}`
    : ''
  return (
    `${what} began ${readableMoment(request.askedAt)} with ${courier}, tracking number ` +
    `${request.trackingNumber}${ewayBill}, and did not finish. Finish it to issue the ${paper} and email the shopper.`
  )
}
