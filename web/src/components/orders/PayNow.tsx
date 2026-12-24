import { buttonStyle } from '@/components/ui/Button'
import { payPageOf, type ShownOrder } from '@/lib/orders'
import { readableUntil } from '@/lib/payments'

/** What the order's pages say when "Pay now" would start no payment (#141). */
export const NOT_NOW: Record<Exclude<ShownOrder['payNow'], 'YES' | 'NOT_WAITING'>, string> = {
  BEING_CHECKED: 'We have a payment for this order and are checking it. Please do not pay again.',
  TOO_LATE:
    'The time to pay for this order is over. Unless a payment reached us in time, we cancel the order, and nothing is charged.',
  ATTEMPTS_USED_UP:
    'This order was tried too often to be paid again. Unless a payment reached us in time, we cancel the order when its time to pay is over.',
}

/**
 * "Pay now" for an order that waits for its payment online (#141), on the order's page and on its confirmation page.
 * The API says whether a payment would start (`payNow`) and until when (`payBefore`); this works out nothing.
 *
 * The button is a plain link, never a link of Next.js: the pay page brings the security policy that lets Razorpay's
 * script in, and only a page loaded from the beginning gets it. Each press is one visit of the pay page, and so the
 * order's next attempt.
 */
export function PayNow({ order }: { order: Pick<ShownOrder, 'number' | 'payNow' | 'payBefore'> }) {
  if (order.payNow === 'NOT_WAITING') return null
  if (order.payNow !== 'YES') return <p>{NOT_NOW[order.payNow]}</p>
  return (
    <div className="space-y-3">
      {order.payBefore != null && (
        <p>Your order waits for its payment until {readableUntil(order.payBefore)}.</p>
      )}
      <a href={payPageOf(order.number)} className={buttonStyle()}>
        Pay now
      </a>
    </div>
  )
}
