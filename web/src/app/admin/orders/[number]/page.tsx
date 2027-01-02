import { Check, Printer } from 'lucide-react'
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
import { moneyAfterAdminCancel } from '@/lib/admin-cancel'
import type { Courier } from '@/lib/admin-ship'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableDate, readableMoment } from '@/lib/dates'
import { daysOf } from '@/lib/delivery'
import { formatPaise } from '@/lib/format'
import { stepOf } from '@/lib/orders'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'
import {
  ATTEMPTS,
  CANCEL_REASONS,
  REFUND_REASONS,
  REFUNDS,
  cameBackInWords,
  cashInWords,
  correctedInWords,
  happeningsOf,
  invoiceInWords,
  mismatchInWords,
  moverOf,
  orderPage,
  paidBackBy,
  paybackInWords,
  paymentInWords,
  returnInWords,
  unfinishedShipping,
  WAYS,
  type AdminAttempt,
  type AdminOrder,
  type AdminRefund,
} from '../words'
import { AdminAskReturn } from './AdminAskReturn'
import { AdminCancel } from './AdminCancel'
import { AdminAcceptReturn } from './AdminAcceptReturn'
import { AdminCash } from './AdminCash'
import { AdminCashPayback } from './AdminCashPayback'
import { AdminCorrectTracking } from './AdminCorrectTracking'
import { AdminDeclineReturn } from './AdminDeclineReturn'
import { AdminDeliver } from './AdminDeliver'
import { AdminPack } from './AdminPack'
import { AdminSendBack } from './AdminSendBack'
import { AdminShip } from './AdminShip'
import { slipPage } from './packing-slip/slip'
import { barsOf, hasOtherSteps, MAY, nextStepOf, type Bar } from './steps'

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
 * its delivery challan, and marks it delivered (#435), and its parcel follows the sale's. The parcel on its way offers
 * "Correct the tracking number", and "What happened" lists each correction with both numbers (#453). While a parcel
 * is made up, "Next step" links to its packing slip (#454). The couriers
 * are read only while the order or its replacement can be shipped.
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
    // The shopper, every admin who moved it or corrected a tracking number, and the admins who recorded its cash and
    // its cash paid back, with one call. An account that was deleted is not in the answer.
    const ids = [
      ...new Set([
        order.shopperId,
        ...order.history.flatMap(({ by, byId }) => (by === 'ADMIN' && byId ? [byId] : [])),
        ...order.trackingCorrections.map(({ byId }) => byId),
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

  const next = nextStepOf(order)
  const others = hasOtherSteps(order)
  const stops = MAY.cancel(order)

  // Every button keeps its place in the page, whether it shows or not, so that what it said after a press stays in
  // sight when the page loads the order again (#424).
  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/orders', text: 'Orders' }]}
        title={`Order ${order.number}`}
        beside={<StatusBadge status={order.status} />}
        line={`Placed ${readableMoment(order.placedAt)} · ${WAYS[order.paymentMethod]} · ${formatPaise(order.totalPaise)}`}
      />
      <Bars bars={barsOf(order)} />
      <div className="grid items-start gap-6 lg:grid-cols-3">
        <div className="space-y-6 lg:col-span-2">
          <section
            aria-labelledby={next ? 'next-step' : undefined}
            className={
              next ? 'space-y-4 rounded-xl border-2 border-primary-dark bg-card p-5' : 'space-y-4'
            }
          >
            {next && (
              <div className="space-y-1">
                <h2 id="next-step" className="text-sm font-semibold text-secondary-foreground">
                  Next step
                </h2>
                <p className="font-heading text-2xl font-semibold">{next.title}</p>
                <p className="text-sm">{next.what}</p>
                {MAY.printSlip(order) && (
                  <TextLink href={slipPage(order.number)} standsAlone>
                    <Printer aria-hidden className="mr-2 size-4 shrink-0" />
                    Print the packing slip
                  </TextLink>
                )}
              </div>
            )}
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
            <AdminCash order={order} />
            <AdminAcceptReturn order={order} />
            <AdminAcceptReturn order={order} replacement />
            <AdminCashPayback order={order} />
          </section>
          <section
            aria-labelledby={others ? 'other-steps' : undefined}
            className={others ? 'space-y-3 rounded-xl border border-border p-5' : 'space-y-3'}
          >
            {others && (
              <h2 id="other-steps" className="text-lg font-bold">
                Other steps
              </h2>
            )}
            <AdminSendBack order={order} />
            <AdminAskReturn
              order={order}
              until={order.returnLastDay ? readableDate(order.returnLastDay) : null}
            />
            <AdminDeclineReturn order={order} />
          </section>
          {returned && (
            <section
              aria-labelledby="the-return"
              className="space-y-2 rounded-xl border border-border p-5"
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
              className="space-y-2 rounded-xl border border-border p-5"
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
          <section
            aria-labelledby="happened"
            className="space-y-3 rounded-xl border border-border p-5"
          >
            <h2 id="happened" className="text-lg font-bold">
              What happened
            </h2>
            <ol className="space-y-3 text-sm">
              {happeningsOf(order).map(({ step, correction }) =>
                step ? (
                  <li key={`${step.at} ${step.to}`} className="space-y-1">
                    <p>
                      <span className="font-medium">{stepOf(step)}</span>
                      {` ${moverOf(step, names)}, ${readableMoment(step.at)}`}
                    </p>
                    {step.deliveredOn && (
                      <p>{`Reached the shopper on ${readableDate(step.deliveredOn)}, as the courier said.`}</p>
                    )}
                    {step.reason && <p>{`Why: ${CANCEL_REASONS[step.reason]}`}</p>}
                    {step.note && (
                      <p className="text-muted-foreground wrap-anywhere">{step.note}</p>
                    )}
                  </li>
                ) : (
                  <li key={`${correction.at} ${correction.to}`} className="space-y-1">
                    <p>
                      <span className="font-medium">{correctedInWords(correction)}</span>
                      {` ${moverOf({ by: 'ADMIN', byId: correction.byId }, names)}, ${readableMoment(correction.at)}`}
                    </p>
                    <p className="wrap-anywhere">{`From ${correction.from} to ${correction.to}.`}</p>
                  </li>
                ),
              )}
            </ol>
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
          </section>
        </div>
        <div className="space-y-6">
          <dl className="space-y-3 rounded-xl border border-border p-5 text-sm">
            <Detail term="Placed">{readableMoment(order.placedAt)}</Detail>
            <Detail term="Shopper">
              {shopper === undefined ? (
                'An account that was deleted'
              ) : (
                <TextLink href={`/admin/users/${order.shopperId}` as Route} standsAlone>
                  {shopper}
                </TextLink>
              )}
            </Detail>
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
            {order.invoiceNumber && (
              <Detail term="GST invoice">
                <p>{invoiceInWords(order.invoiceNumber, order.creditNoteNumber)}</p>
                <DownloadInvoice invoice={order.invoiceNumber} />
                {order.creditNoteNumber && (
                  <DownloadCreditNote creditNote={order.creditNoteNumber} />
                )}
                {order.challanNumber && (
                  <>
                    <p>{`The replacement left with delivery challan ${order.challanNumber}.`}</p>
                    <DownloadChallan challan={order.challanNumber} />
                  </>
                )}
              </Detail>
            )}
          </dl>
          <DeliverTo order={order} />
          <ParcelOf
            parcel={order.shipment}
            status={order.status}
            follow="Follow the parcel"
            ewayBill={order.shipRequest?.ewayBillNumber}
          >
            {order.shipment && <AdminCorrectTracking order={order} parcel={order.shipment} />}
          </ParcelOf>
          <ParcelOf
            parcel={order.replacementShipment}
            status={order.status}
            follow="Follow the replacement"
            replacement
            ewayBill={order.replacementShipRequest?.ewayBillNumber}
          >
            {order.replacementShipment && (
              <AdminCorrectTracking order={order} parcel={order.replacementShipment} replacement />
            )}
          </ParcelOf>
          {order.payments.length > 0 && (
            <section
              aria-labelledby="payments"
              className="space-y-2 rounded-xl border border-border p-5"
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
              className="space-y-2 rounded-xl border border-border p-5"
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
          <section
            aria-labelledby={stops ? 'must-stop' : undefined}
            className={stops ? 'space-y-3 rounded-xl border border-border p-5' : 'space-y-3'}
          >
            {stops && (
              <div className="space-y-1">
                <h2 id="must-stop" className="text-lg font-bold">
                  If it must stop
                </h2>
                <p className="text-sm">{moneyAfterAdminCancel(order)}</p>
              </div>
            )}
            <AdminCancel order={order} />
          </section>
        </div>
      </div>
    </AdminFrame>
  )
}

/**
 * The way of the order as five bars, done in dark teal with a tick, the next one in teal. A screen reader hears each
 * with where it stands, such as "Packed, done".
 */
function Bars({ bars }: { bars: Bar[] | null }) {
  if (bars === null) return null
  return (
    <section aria-labelledby="where-it-stands">
      <h2 id="where-it-stands" className="sr-only">
        Where the order stands
      </h2>
      {/* Each bar is at least as wide as its word, and on a phone the tick stands above the word: five words with
          their ticks are wider than a phone of 360 pixels in one row. */}
      <ol className="flex gap-1 sm:gap-2">
        {bars.map(({ name, state }) => (
          <li key={name} className="flex-1 space-y-2">
            <span
              aria-hidden
              className={`block h-2 rounded-full ${state === 'done' ? 'bg-primary-dark' : state === 'next' ? 'bg-primary' : 'bg-muted'}`}
            />
            <span
              className={`flex flex-col items-start gap-0.5 text-xs sm:flex-row sm:items-center sm:gap-1 sm:text-sm ${state === 'to come' ? 'text-muted-foreground' : 'font-semibold'}`}
            >
              {state === 'done' ? (
                <Check aria-hidden className="size-4 shrink-0" />
              ) : (
                <span aria-hidden className="size-4 sm:hidden" />
              )}
              {name}
              {state !== 'to come' && <span className="sr-only">{`, ${state}`}</span>}
            </span>
          </li>
        ))}
      </ol>
    </section>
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
    <div className="space-y-1">
      <dt className="font-semibold">{term}</dt>
      <dd className="space-y-1 wrap-anywhere">{children}</dd>
    </div>
  )
}
