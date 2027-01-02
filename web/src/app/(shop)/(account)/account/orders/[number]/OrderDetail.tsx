import {
  DownloadChallan,
  DownloadCreditNote,
  DownloadInvoice,
} from '@/components/orders/DownloadInvoice'
import {
  DeliverTo,
  OrderLines,
  OrderSums,
  ParcelOf,
  StatusBadge,
} from '@/components/orders/OrderParts'
import { PayNow } from '@/components/orders/PayNow'
import { TextLink } from '@/components/ui/TextLink'
import {
  dayOf,
  paymentOf,
  returnUntil,
  stepDayOf,
  stepOf,
  whereItStands,
  type ShownOrder,
} from '@/lib/orders'
import { BuyAgain } from './BuyAgain'
import { CancelOrder } from './CancelOrder'

/**
 * One order of the shopper: where it stands and how it is paid, every step it took, and the order as it was placed.
 * "Pay now" (#141) stands with how it is paid, while the API says that a payment would start. "Buy again" (#356)
 * follows, and then "Cancel order" (#137), while the API says that the shopper may cancel. Once the order left the
 * shop, its parcel follows, with the courier's page of it (#149). The GST invoice (#156) stands with what it is about,
 * the amounts, and so does the credit note that took it back (#388). A delivered order says until when the shopper
 * may ask to return it (#151). The replacement of a returned order has a parcel of its own, and travels with a delivery
 * challan under the same invoice, which the shopper downloads there too (#435).
 */
export function OrderDetail({ order }: { order: ShownOrder }) {
  const mayReturn = returnUntil(order)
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
        {mayReturn && <p>{mayReturn}</p>}
        <p className="text-muted-foreground">{`Placed on ${dayOf(order.placedAt)}`}</p>
        <p>{paymentOf(order)}</p>
        <PayNow order={order} />
      </section>

      <BuyAgain number={order.number} />
      <CancelOrder order={order} />
      <ParcelOf parcel={order.shipment} status={order.status} />
      <ParcelOf
        parcel={order.replacementShipment}
        status={order.status}
        follow="Follow your replacement"
        replacement
      />

      <section aria-labelledby="happened" className="space-y-2 rounded-lg border border-border p-4">
        <h2 id="happened" className="text-lg font-bold">
          What happened
        </h2>
        <ol className="space-y-1 text-sm">
          {order.history.map((step) => (
            <li key={`${step.at} ${step.to}`}>
              {stepOf(step)} on {stepDayOf(step)}
            </li>
          ))}
        </ol>
      </section>

      <OrderLines order={order} />
      <OrderSums order={order} />
      {order.invoiceNumber && (
        <section
          aria-labelledby="invoice"
          className="space-y-2 rounded-lg border border-border p-4"
        >
          <h2 id="invoice" className="text-lg font-bold">
            GST invoice
          </h2>
          <p className="text-sm">{`Invoice number ${order.invoiceNumber}`}</p>
          <DownloadInvoice invoice={order.invoiceNumber} order={order.number} />
          {order.creditNoteNumber && (
            <>
              <p className="text-sm">
                {`Credit note number ${order.creditNoteNumber}. It takes the whole invoice back, because the order came back to the shop.`}
              </p>
              <DownloadCreditNote creditNote={order.creditNoteNumber} order={order.number} />
            </>
          )}
          {order.challanNumber && (
            <>
              <p className="text-sm">
                {`Delivery challan number ${order.challanNumber}. Your replacement travels with it, under the same invoice, at no charge.`}
              </p>
              <DownloadChallan challan={order.challanNumber} order={order.number} />
            </>
          )}
          <p className="hidden text-sm text-muted-foreground noscript:block">
            The download needs JavaScript.
          </p>
        </section>
      )}
      <DeliverTo order={order} />

      <TextLink href="/account/orders" standsAlone>
        All your orders
      </TextLink>
    </>
  )
}
