import {
  DeliverTo,
  OrderLines,
  OrderSums,
  ParcelOf,
  StatusBadge,
} from '@/components/orders/OrderParts'
import { PayNow } from '@/components/orders/PayNow'
import { TextLink } from '@/components/ui/TextLink'
import { dayOf, paymentOf, stepOf, whereItStands, type ShownOrder } from '@/lib/orders'
import { BuyAgain } from './BuyAgain'
import { CancelOrder } from './CancelOrder'

/**
 * One order of the shopper: where it stands and how it is paid, every step it took, and the order as it was placed.
 * "Pay now" (#141) stands with how it is paid, while the API says that a payment would start. "Buy again" (#356)
 * follows, and then "Cancel order" (#137), while the API says that the shopper may cancel. Once the order left the
 * shop, its parcel follows, with the courier's page of it (#149); returns (#151) and the invoice (#156) each bring
 * their own, beside them.
 */
export function OrderDetail({ order }: { order: ShownOrder }) {
  return (
    <>
      <section aria-labelledby="standing" className="space-y-3">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <h1 id="standing" className="text-2xl font-bold">
            {`Order ${order.number}`}
          </h1>
          <StatusBadge status={order.status} />
        </div>
        <p>{whereItStands(order)}</p>
        <p className="text-muted-foreground">{`Placed on ${dayOf(order.placedAt)}`}</p>
        <p>{paymentOf(order)}</p>
        <PayNow order={order} />
      </section>

      <BuyAgain number={order.number} />
      <CancelOrder order={order} />
      <ParcelOf parcel={order.shipment} />

      <section aria-labelledby="happened" className="space-y-2 rounded-lg border border-border p-4">
        <h2 id="happened" className="text-lg font-bold">
          What happened
        </h2>
        <ol className="space-y-1 text-sm">
          {order.history.map((step) => (
            <li key={`${step.at} ${step.to}`}>
              {stepOf(step)} on {dayOf(step.at)}
            </li>
          ))}
        </ol>
      </section>

      <OrderLines order={order} />
      <OrderSums order={order} />
      <DeliverTo order={order} />

      <TextLink href="/account/orders" standsAlone>
        All your orders
      </TextLink>
    </>
  )
}
