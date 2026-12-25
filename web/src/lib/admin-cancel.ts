import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { formatPaise } from './format'

/** What an admin sends to cancel an order (#153), and the cancel as the API made it the first time. */
export type AdminCancelAsked = components['schemas']['AdminOrderCancelAsked']
export type AdminCancelled = components['schemas']['AdminOrderCancelledView']
/** Why an admin cancels, which the shopper is told in their own words. */
export type CancelReason = AdminCancelAsked['reason']

/**
 * An admin cancels an order that is not shipped yet. It sends the status that the page showed, so the cancel succeeds
 * only while the order is still there, and one key for each dialog that the page opened, so a second press after a
 * lost answer is the same cancel and gets the same answer.
 */
export function cancelAsAdmin(
  number: string,
  asked: AdminCancelAsked,
  key: string,
): Promise<AdminCancelled> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/cancellation', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * What becomes of the money, as the dialog before an admin's cancel says it. The amount is the API's own: every
 * payment that Razorpay took, less one that went back by itself as paid twice, which is what the cancel refunds.
 */
export function moneyAfterAdminCancel(order: {
  paymentMethod: 'ONLINE' | 'CASH_ON_DELIVERY'
  refundIfCancelledPaise?: number | null
}): string {
  if (order.paymentMethod === 'CASH_ON_DELIVERY')
    return 'It was to be paid in cash on delivery, so nothing goes back.'
  const back = order.refundIfCancelledPaise ?? 0
  if (back > 0)
    return `${formatPaise(back)} goes back to the shopper, to the account or card that paid it.`
  return 'Razorpay took no money for it, so nothing goes back.'
}
