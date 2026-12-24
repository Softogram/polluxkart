import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { formatPaise } from './format'
import type { ShownOrder } from './orders'

/** A cancel, as the API made it the first time (#137). */
export type Cancelled = components['schemas']['OrderCancelledView']

/**
 * The shopper cancels their own order. It sends the status that the page showed, so the cancel succeeds only while
 * the order is still there, and one key for each question that the page asked, so a second press after a lost
 * answer is the same cancel and gets the same answer.
 */
export function cancelOrder(
  number: string,
  from: ShownOrder['status'],
  key: string,
): Promise<Cancelled> {
  return unwrap(
    browserApi.POST('/api/v1/orders/{number}/cancellation', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: { from },
    }),
  )
}

/**
 * What becomes of the money, as the question before a cancel says it. The amount is the order's total, which is what
 * a payment that Razorpay took is: the API refunds every payment of the order in full.
 */
export function moneyAfterCancelling(
  order: Pick<ShownOrder, 'paymentMethod' | 'paymentStatus' | 'totalPaise'>,
): string {
  if (order.paymentMethod === 'CASH_ON_DELIVERY')
    return 'It was to be paid in cash on delivery, so you pay nothing.'
  if (order.paymentStatus === 'CAPTURED') {
    return `We give back all ${formatPaise(order.totalPaise)} to the account or card that you paid with. Your bank shows it within 7 working days.`
  }
  return 'It is not paid yet. If money left your account for this order, it goes back to you by itself.'
}
