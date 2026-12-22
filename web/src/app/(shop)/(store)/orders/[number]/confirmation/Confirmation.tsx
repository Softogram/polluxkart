import { Ban, Clock, PackageCheck, type LucideIcon } from 'lucide-react'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { buttonStyle } from '@/components/ui/Button'
import { linesOf, readablePhone } from '@/lib/address'
import { gstNote } from '@/lib/checkout'
import { daysOf } from '@/lib/delivery'
import { formatPaise } from '@/lib/format'
import { itemsIn } from '@/lib/items'
import { dayOf, headingOf, type OrderLine, type ShownOrder } from '@/lib/orders'

/** The parcel is still to come. */
const ON_ITS_WAY: readonly ShownOrder['status'][] = ['CONFIRMED', 'PACKED', 'SHIPPED']

const ICONS: Partial<Record<ShownOrder['status'], LucideIcon>> = {
  PENDING_PAYMENT: Clock,
  CANCELLED: Ban,
}

/**
 * One order as it was placed: where it stands, what was ordered, the sums as the checkout showed them, and where it
 * goes. Every amount is the order's own, and nothing here adds anything up.
 */
export function Confirmation({ order }: { order: ShownOrder }) {
  const Icon = ICONS[order.status] ?? PackageCheck
  return (
    <>
      <section aria-labelledby="standing" className="space-y-3">
        <div className="flex size-20 items-center justify-center rounded-full bg-muted">
          <Icon aria-hidden className="size-10 text-muted-foreground" />
        </div>
        <h1 id="standing" className="text-2xl font-bold">
          {headingOf(order)}
        </h1>
        <p>
          Your order number is <strong>{order.number}</strong>, placed on {dayOf(order.placedAt)}.
        </p>
        <WhatComesNext order={order} />
      </section>

      <section aria-labelledby="lines" className="rounded-lg border border-border">
        <h2 id="lines" className="p-4 pb-0 text-lg font-bold">
          What you ordered
        </h2>
        <ul className="divide-y divide-border">
          {order.lines.map((line, index) => (
            // A line has no id of its own here, and the order never changes its lines.
            <Line key={index} line={line} />
          ))}
        </ul>
      </section>

      <section aria-labelledby="sums" className="space-y-2 rounded-lg border border-border p-4">
        <h2 id="sums" className="text-lg font-bold">
          What it costs
        </h2>
        <dl className="space-y-2 text-sm">
          <Row term={itemsIn(order.units)}>{formatPaise(order.goodsPaise)}</Row>
          {order.discountPaise > 0 && (
            <Row term="Discount">-{formatPaise(order.discountPaise)}</Row>
          )}
          <Row term="Delivery">
            {order.deliveryFeePaise === 0 ? 'Free' : formatPaise(order.deliveryFeePaise)}
          </Row>
          {order.cashFeePaise > 0 && (
            <Row term="Cash on Delivery fee">{formatPaise(order.cashFeePaise)}</Row>
          )}
          <div className="flex items-baseline justify-between gap-2 border-t border-border pt-2">
            <dt className="text-base font-bold">Total</dt>
            <dd className="font-heading text-xl font-bold">{formatPaise(order.totalPaise)}</dd>
          </div>
        </dl>
        <p className="text-sm text-muted-foreground">{gstNote(order)}</p>
      </section>

      <section aria-labelledby="goes-to" className="space-y-1 rounded-lg border border-border p-4">
        <h2 id="goes-to" className="text-lg font-bold">
          Deliver to
        </h2>
        <address className="text-sm not-italic">
          <span className="block font-medium">{order.deliverTo.name}</span>
          {linesOf(order.deliverTo).map((line) => (
            <span key={line} className="block">
              {line}
            </span>
          ))}
          <span className="block">Phone {readablePhone(order.deliverTo.phone)}</span>
        </address>
      </section>

      <Link href="/" className={buttonStyle()}>
        Go on shopping
      </Link>
    </>
  )
}

/**
 * What happens next, while the parcel is still to come. After that, such as for an order that is delivered or
 * cancelled, nothing here would be true any more, and #136 gives the words for each.
 */
function WhatComesNext({ order }: { order: ShownOrder }) {
  if (order.status === 'PENDING_PAYMENT') {
    return <p>When your payment is through, we send you an email.</p>
  }
  if (!ON_ITS_WAY.includes(order.status)) return null
  return (
    <>
      {order.paymentMethod === 'CASH_ON_DELIVERY' && (
        <p>You pay {formatPaise(order.totalPaise)} in cash when the parcel comes.</p>
      )}
      <p>We deliver it in {daysOf(order.fewestDays, order.mostDays)}.</p>
      <p className="text-muted-foreground">We also send this to you by email.</p>
    </>
  )
}

/** One line as it was bought. No link: the product may have changed or gone since. */
function Line({ line }: { line: OrderLine }) {
  return (
    <li className="flex gap-3 p-4">
      {line.picture ? (
        <ProductPicture
          files={line.picture.files}
          alt=""
          sizes="64px"
          className="size-16 shrink-0 rounded-md border border-border"
        />
      ) : (
        <div className="size-16 shrink-0 rounded-md border border-border" />
      )}
      <div className="min-w-0 grow space-y-1">
        <p className="text-xs tracking-wide text-muted-foreground uppercase">{line.brand}</p>
        <p className="font-medium break-words">
          {line.name}
          {line.choices && <span className="text-muted-foreground">, {line.choices}</span>}
        </p>
        <div className="flex flex-wrap items-baseline justify-between gap-2 text-sm">
          <p>
            Quantity {line.quantity}
            <span className="text-muted-foreground">
              {' '}
              at {formatPaise(line.unitPricePaise)} each
            </span>
          </p>
          <p className="font-heading font-bold">{formatPaise(line.amountPaise)}</p>
        </div>
      </div>
    </li>
  )
}

function Row({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div className="flex flex-wrap items-baseline justify-between gap-x-2">
      <dt>{term}</dt>
      <dd className="font-medium">{children}</dd>
    </div>
  )
}
