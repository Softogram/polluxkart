import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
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
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import type { Courier } from '@/lib/admin-ship'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableDate, readableMoment } from '@/lib/dates'
import { daysOf } from '@/lib/delivery'
import { formatPaise } from '@/lib/format'
import { stepOf } from '@/lib/orders'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import {
  ATTEMPTS,
  CANCEL_REASONS,
  REFUND_REASONS,
  REFUNDS,
  cameBackInWords,
  cashInWords,
  invoiceInWords,
  mismatchInWords,
  moverOf,
  orderPage,
  paidBackBy,
  paybackInWords,
  paymentInWords,
  returnInWords,
  unfinishedShipping,
  type AdminAttempt,
  type AdminOrder,
  type AdminRefund,
} from '../words'
import { AdminAskReturn } from './AdminAskReturn'
import { AdminCancel } from './AdminCancel'
import { AdminAcceptReturn } from './AdminAcceptReturn'
import { AdminCash } from './AdminCash'
import { AdminCashPayback } from './AdminCashPayback'
import { AdminDeclineReturn } from './AdminDeclineReturn'
import { AdminDeliver } from './AdminDeliver'
import { AdminPack } from './AdminPack'
import { AdminSendBack } from './AdminSendBack'
import { AdminShip } from './AdminShip'

export const metadata: Metadata = {
  title: 'An order',
  description: `One order of ${SHOP_NAME}, with whom it goes to and what to pack, for the people who run it.`,
}

/**
 * One order of any shopper, with everything to pack and send it (#147): "Mark as packed" and "Ship this order" (#149),
 * "Mark as delivered" and "Record the cash" (#150), "Record as come back" (#152) beside its cancel (#153), "Record a
 * return asked for" and "Decline the return" (#151), "Accept the return" (#401), "Record the cash paid back" (#402),
 * each from what the API allows now, the parcel once it left, what came back of it or of its return, where it stands
 * with its return, and the cash paid back. A return accepted with a replacement ships it, "Ship the replacement" with
 * its delivery challan, and marks it delivered (#435), and its parcel follows the sale's. The couriers are read only
 * while the order or its replacement can be shipped.
 * There is no loading page above it, so an order that does not exist never answers with status 200 first.
 */
export default async function OrderPage({ params }: PageProps<'/admin/orders/[number]'>) {
  const { number } = await params
  let order: AdminOrder
  let names: ReadonlyMap<string, string>
  let couriers: readonly Courier[] = []
  try {
    order = await unwrap(
      serverApi.GET('/api/v1/admin/orders/{number}', { params: { path: { number } } }),
    )
    if (
      order.allowedMoves.includes('SHIPPED') ||
      order.allowedMoves.includes('REPLACEMENT_SHIPPED')
    )
      couriers = (await unwrap(serverApi.GET('/api/v1/admin/shipping/couriers'))).items
    // The shopper, every admin who moved it, and the admins who recorded its cash and its cash paid back, with one
    // call. An account that was deleted is not in the answer.
    const ids = [
      ...new Set([
        order.shopperId,
        ...order.history.flatMap(({ by, byId }) => (by === 'ADMIN' && byId ? [byId] : [])),
        ...(order.cashCollection ? [order.cashCollection.collectedBy] : []),
        ...(order.cashPayback ? [order.cashPayback.paidBackBy] : []),
      ]),
    ]
    const named = await unwrap(
      serverApi.GET('/api/v1/admin/users/names', { params: { query: { id: ids } } }),
    )
    names = new Map(named.items.map(({ id, name }) => [id, name]))
  } catch (error) {
    return <PageFailed error={error} page={orderPage(number)} />
  }
  const shopper = names.get(order.shopperId)
  const returned = returnInWords(order)
  // An order comes back either by the courier (#152) or by its return accepted (#401), never both.
  const cameBack = order.sentBack ?? order.returned

  return (
    <AdminFrame>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <h1 className="text-2xl font-bold">{`Order ${order.number}`}</h1>
        <StatusBadge status={order.status} />
      </div>
      <dl className="space-y-3">
        <Detail term="Placed">{readableMoment(order.placedAt)}</Detail>
        <Detail term="Payment">
          <p>{paymentInWords(order)}</p>
          {order.cashCollection && <p>{cashInWords(order.cashCollection, names)}</p>}
          {order.cashPayback && (
            <>
              <p>{paybackInWords(order.cashPayback)}</p>
              <p>{paidBackBy(order.cashPayback, names)}</p>
            </>
          )}
        </Detail>
        <Detail term="Promised">
          {`${daysOf(order.fewestDays, order.mostDays)} from the day of the order`}
        </Detail>
        <Detail term="Account">
          {shopper === undefined ? (
            'An account that was deleted'
          ) : (
            <TextLink href={`/admin/users/${order.shopperId}` as Route} standsAlone>
              {shopper}
            </TextLink>
          )}
        </Detail>
        {order.invoiceNumber && (
          <Detail term="GST invoice">
            <p>{invoiceInWords(order.invoiceNumber, order.creditNoteNumber)}</p>
            <DownloadInvoice invoice={order.invoiceNumber} />
            {order.creditNoteNumber && <DownloadCreditNote creditNote={order.creditNoteNumber} />}
            {order.challanNumber && (
              <>
                <p>{`The replacement left with delivery challan ${order.challanNumber}.`}</p>
                <DownloadChallan challan={order.challanNumber} />
              </>
            )}
          </Detail>
        )}
      </dl>
      <AdminPack order={order} />
      <AdminShip
        order={order}
        couriers={couriers}
        began={order.shipRequest ? unfinishedShipping(order.shipRequest, couriers) : null}
      />
      <AdminDeliver order={order} />
      <AdminShip
        order={order}
        couriers={couriers}
        began={
          order.replacementShipRequest
            ? unfinishedShipping(order.replacementShipRequest, couriers, true)
            : null
        }
        replacement
      />
      <AdminDeliver order={order} replacement />
      <AdminSendBack order={order} />
      <AdminAskReturn
        order={order}
        until={order.returnLastDay ? readableDate(order.returnLastDay) : null}
      />
      <AdminDeclineReturn order={order} />
      <AdminAcceptReturn order={order} />
      <AdminAcceptReturn order={order} replacement />
      <AdminCash order={order} />
      <AdminCashPayback order={order} />
      <AdminCancel order={order} />
      <ParcelOf
        parcel={order.shipment}
        status={order.status}
        follow="Follow the parcel"
        ewayBill={order.shipRequest?.ewayBillNumber}
      />
      <ParcelOf
        parcel={order.replacementShipment}
        status={order.status}
        follow="Follow the replacement"
        replacement
        ewayBill={order.replacementShipRequest?.ewayBillNumber}
      />
      {returned && (
        <section
          aria-labelledby="the-return"
          className="space-y-2 rounded-lg border border-border p-4"
        >
          <h2 id="the-return" className="text-lg font-bold">
            The return
          </h2>
          <p className="text-sm">{returned}</p>
        </section>
      )}
      {cameBack && (
        <section
          aria-labelledby="came-back"
          className="space-y-2 rounded-lg border border-border p-4"
        >
          <h2 id="came-back" className="text-lg font-bold">
            What came back
          </h2>
          <ul className="space-y-1 text-sm">
            {cameBack.map((line, index) => (
              // In the order of the lines, which never change.
              <li key={index}>
                <span className="font-medium">{nameOf(order.lines[index])}</span>
                {`: ${cameBackInWords(line)}`}
              </li>
            ))}
          </ul>
        </section>
      )}

      <OrderLines order={order} heading="What was ordered" />
      <OrderSums order={order} coupon={order.couponCode} />
      <DeliverTo order={order} />

      {order.payments.length > 0 && (
        <section
          aria-labelledby="payments"
          className="space-y-2 rounded-lg border border-border p-4"
        >
          <h2 id="payments" className="text-lg font-bold">
            Payments
          </h2>
          <ol className="divide-y divide-border">
            {order.payments.map((attempt) => (
              <Attempt key={attempt.attempt} attempt={attempt} />
            ))}
          </ol>
        </section>
      )}

      {order.refunds.length > 0 && (
        <section
          aria-labelledby="refunds"
          className="space-y-2 rounded-lg border border-border p-4"
        >
          <h2 id="refunds" className="text-lg font-bold">
            Refunds
          </h2>
          <ol className="divide-y divide-border">
            {order.refunds.map((refund) => (
              <Refund key={`${refund.attempt} ${refund.requestedAt}`} refund={refund} />
            ))}
          </ol>
        </section>
      )}

      <section aria-labelledby="happened" className="space-y-2 rounded-lg border border-border p-4">
        <h2 id="happened" className="text-lg font-bold">
          What happened
        </h2>
        <ol className="space-y-3 text-sm">
          {order.history.map((step) => (
            <li key={`${step.at} ${step.to}`} className="space-y-1">
              <p>
                <span className="font-medium">{stepOf(step)}</span>
                {` ${moverOf(step, names)}, ${readableMoment(step.at)}`}
              </p>
              {step.reason && <p>{`Why: ${CANCEL_REASONS[step.reason]}`}</p>}
              {step.note && <p className="text-muted-foreground wrap-anywhere">{step.note}</p>}
            </li>
          ))}
        </ol>
      </section>

      <p className="flex flex-wrap gap-x-6 text-sm">
        <TextLink
          href={`/admin/audit?${new URLSearchParams({ subject: order.number })}` as Route}
          standsAlone
        >
          Everything done to this order
        </TextLink>
        <TextLink href="/admin/orders" standsAlone>
          Back to the orders
        </TextLink>
      </p>
    </AdminFrame>
  )
}

/** One attempt to pay online, with the ids that find it in Razorpay's dashboard. */
function Attempt({ attempt }: { attempt: AdminAttempt }) {
  const { amountPaise, startedAt, capturedAt, razorpayOrderId, razorpayPaymentId, mismatch } =
    attempt
  return (
    <li className="space-y-1 py-3 text-sm first:pt-0 last:pb-0">
      <p>
        <span className="font-medium">{ATTEMPTS[attempt.status]}</span>
        {` ${formatPaise(amountPaise)}, started ${readableMoment(startedAt)}`}
        {capturedAt && `, paid ${readableMoment(capturedAt)}`}
      </p>
      {mismatch && (
        <p className="rounded-md border border-warning px-4 py-3">
          {`${mismatchInWords(mismatch, amountPaise)} Seen ${readableMoment(mismatch.at)}.`}
        </p>
      )}
      {razorpayOrderId && (
        <p className="text-muted-foreground">
          Order at Razorpay: <span className="font-mono break-all">{razorpayOrderId}</span>
        </p>
      )}
      {razorpayPaymentId && (
        <p className="text-muted-foreground">
          Payment at Razorpay: <span className="font-mono break-all">{razorpayPaymentId}</span>
        </p>
      )}
    </li>
  )
}

/** One refund of an attempt's money, with the id that finds it in Razorpay's dashboard. */
function Refund({ refund }: { refund: AdminRefund }) {
  const { amountPaise, attempt, requestedAt, endedAt, razorpayRefundId } = refund
  return (
    <li className="space-y-1 py-3 text-sm first:pt-0 last:pb-0">
      <p>
        <span className="font-medium">{REFUNDS[refund.status]}</span>
        {` ${formatPaise(amountPaise)} of payment ${attempt}, because ${REFUND_REASONS[refund.reason]}`}
      </p>
      <p className="text-muted-foreground">
        {`Asked ${readableMoment(requestedAt)}`}
        {endedAt && `, ended ${readableMoment(endedAt)}`}
      </p>
      {razorpayRefundId && (
        <p className="text-muted-foreground">
          Refund at Razorpay: <span className="font-mono break-all">{razorpayRefundId}</span>
        </p>
      )}
    </li>
  )
}

/** A line as the admin knows it, such as "Galaxy A56, Black". */
function nameOf(line: AdminOrder['lines'][number] | undefined): string {
  if (!line) return 'A line'
  return line.choices ? `${line.name}, ${line.choices}` : line.name
}

function Detail({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div className="sm:flex sm:gap-6">
      <dt className="font-medium sm:w-40 sm:shrink-0">{term}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}
