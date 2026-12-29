import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { formatPaise } from './format'

/** What an admin sends to record a return asked for (#151), and the request as the API made it the first time. */
export type AdminReturnAsked = components['schemas']['AdminOrderReturnRequestAsked']
export type AdminReturnRequested = components['schemas']['AdminOrderReturnRequestedView']
/** Why the shopper asks: the owner's three reasons for a return. */
export type ReturnReason = AdminReturnAsked['reason']
/** What an admin sends to decline a return, and the decline as the API made it the first time. */
export type AdminDeclineAsked = components['schemas']['AdminOrderDeclineAsked']
export type AdminReturnDeclined = components['schemas']['AdminOrderReturnDeclinedView']
/** What an admin sends to accept a return, and the acceptance as the API made it the first time (#401). */
export type AdminAcceptAsked = components['schemas']['AdminOrderAcceptAsked']
export type AdminReturnAccepted = components['schemas']['AdminOrderReturnAcceptedView']
/** A return accepted with a replacement of the same item, as the API made it the first time (#403). */
export type AdminReplacementAccepted = components['schemas']['AdminOrderReplacementAcceptedView']
/** What an admin sends once the cash of a returned order left the shop's bank, and the record of it (#402). */
export type AdminPaybackSent = components['schemas']['AdminOrderPaybackSent']
export type AdminCashPaidBack = components['schemas']['AdminOrderCashPaidBackView']
/** UPI, or a bank transfer by NEFT, RTGS or IMPS. */
export type PaybackWay = AdminPaybackSent['way']

/**
 * An admin records that the shopper of a delivered order asked to return it, with the reason and a note for the shop.
 * It sends the status that the page showed, so it succeeds only while the order is still there, and one key for each
 * dialog, so a second press after a lost answer is the same request and gets the same answer.
 */
export function askReturnAsAdmin(
  number: string,
  asked: AdminReturnAsked,
  key: string,
): Promise<AdminReturnRequested> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-request', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/** An admin declines the return that an order waits for, with the reason that the shopper reads, as above. */
export function declineReturnAsAdmin(
  number: string,
  asked: AdminDeclineAsked,
  key: string,
): Promise<AdminReturnDeclined> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-decline', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin accepts the return that an order waits for, with the units of each line that passed the shop's check and a
 * note for the shop when any is written off (#401), as above.
 */
export function acceptReturnAsAdmin(
  number: string,
  asked: AdminAcceptAsked,
  key: string,
): Promise<AdminReturnAccepted> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-accept', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin accepts the return that an order waits for with a replacement of the same item at no charge, in place of a
 * refund (#403): the same body as an accept, as above. Nothing is refunded, and the invoice stays.
 */
export function replaceReturnAsAdmin(
  number: string,
  asked: AdminAcceptAsked,
  key: string,
): Promise<AdminReplacementAccepted> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-replacement', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin records the cash of a returned order that went back to its shopper from the shop's bank (#402): how much,
 * how, where and the bank's reference, as above.
 */
export function recordPaybackAsAdmin(
  number: string,
  sent: AdminPaybackSent,
  key: string,
): Promise<AdminCashPaidBack> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/cash-payback', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: sent,
    }),
  )
}

/**
 * What becomes of the money, as the dialog before accepting a return says it. The amount is the API's own: for an
 * order paid online every payment that Razorpay took, delivery included, less one that went back by itself as paid
 * twice; for one in cash its total, the cash that the courier collected and the shop now owes.
 */
export function moneyAfterAccept(order: {
  paymentMethod: 'ONLINE' | 'CASH_ON_DELIVERY'
  refundIfReturnedPaise?: number | null
}): string {
  const back = order.refundIfReturnedPaise ?? 0
  if (order.paymentMethod === 'CASH_ON_DELIVERY')
    return `${formatPaise(back)} was paid in cash. The shop owes it back, and pays it to the shopper's UPI ID or bank account.`
  if (back > 0)
    return `${formatPaise(back)} goes back to the shopper, delivery included, to the account or card that paid it.`
  return 'Razorpay took no money for it, so nothing goes back.'
}
