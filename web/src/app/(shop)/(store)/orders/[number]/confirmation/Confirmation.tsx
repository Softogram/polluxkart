import { Ban, Clock, PackageCheck, type LucideIcon } from 'lucide-react'
import Link from 'next/link'
import { DeliverTo, OrderLines, OrderSums } from '@/components/orders/OrderParts'
import { PayNow } from '@/components/orders/PayNow'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { daysOf } from '@/lib/delivery'
import { formatPaise } from '@/lib/format'
import { dayOf, headingOf, ON_ITS_WAY, type ShownOrder } from '@/lib/orders'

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

      <OrderLines order={order} />
      <OrderSums order={order} />
      <DeliverTo order={order} />

      <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
        <Link href="/" className={buttonStyle()}>
          Go on shopping
        </Link>
        <TextLink href="/account/orders" standsAlone>
          All your orders
        </TextLink>
      </div>
    </>
  )
}

/**
 * What happens next, while the parcel is still to come. After that, such as for an order that is delivered or
 * cancelled, nothing here would be true any more; the order's own page (#136) says where it stands.
 */
function WhatComesNext({ order }: { order: ShownOrder }) {
  if (order.status === 'PENDING_PAYMENT') {
    return (
      <>
        <p>When your payment is through, we send you an email.</p>
        <PayNow order={order} />
      </>
    )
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
