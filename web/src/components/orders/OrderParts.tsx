import type { ReactNode } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { Badge } from '@/components/ui/Badge'
import { LINK } from '@/components/ui/TextLink'
import { linesOf, readablePhone } from '@/lib/address'
import { gstNote } from '@/lib/checkout'
import { formatPaise, readableEwayBill } from '@/lib/format'
import { itemsIn } from '@/lib/items'
import {
  STATUSES,
  parcelInWords,
  type OrderLine,
  type OrderStatus,
  type Parcel,
  type ShownOrder,
} from '@/lib/orders'

/*
 * The parts of one order as it was placed, which the confirmation page (#135) and the order's own page (#136)
 * show alike. Every amount is the order's own, and nothing here adds anything up.
 */

type Kind = NonNullable<Parameters<typeof Badge>[0]['kind']>

/** Only pairs that are easy to read: none of the faint ones of #48. */
const KINDS: Record<OrderStatus, Kind> = {
  PENDING_PAYMENT: 'warning',
  CONFIRMED: 'secondary',
  PACKED: 'secondary',
  SHIPPED: 'secondary',
  DELIVERED: 'success',
  RTO: 'outline',
  RETURN_REQUESTED: 'outline',
  RETURNED: 'outline',
  REPLACEMENT_DUE: 'secondary',
  REPLACEMENT_SHIPPED: 'secondary',
  REPLACED: 'success',
  CANCELLED: 'outline',
}

/** The status of an order in a word, never in a colour alone. */
export function StatusBadge({ status }: { status: OrderStatus }) {
  return <Badge kind={KINDS[status]}>{STATUSES[status].word}</Badge>
}

/**
 * What was ordered, line by line, as it was bought.
 *
 * @param heading "What you ordered" for the shopper, and "What was ordered" for admins (#147)
 */
export function OrderLines({
  order,
  heading = 'What you ordered',
}: {
  order: Pick<ShownOrder, 'lines'>
  heading?: string
}) {
  return (
    <section aria-labelledby="lines" className="rounded-lg border border-border">
      <h2 id="lines" className="p-4 pb-0 text-lg font-bold">
        {heading}
      </h2>
      <ul className="divide-y divide-border">
        {order.lines.map((line, index) => (
          // A line has no id of its own here, and the order never changes its lines.
          <Line key={index} line={line} />
        ))}
      </ul>
    </section>
  )
}

type Sums = Pick<
  ShownOrder,
  | 'units'
  | 'goodsPaise'
  | 'discountPaise'
  | 'deliveryFeePaise'
  | 'cashFeePaise'
  | 'totalPaise'
  | 'supply'
  | 'cgstPaise'
  | 'sgstPaise'
  | 'igstPaise'
>

/**
 * The sums as the checkout showed them, with the one sentence of the GST.
 *
 * @param coupon the code that took the discount off, which admins see (#147). The shopper typed it themselves
 */
export function OrderSums({ order, coupon }: { order: Sums; coupon?: string | null }) {
  return (
    <section aria-labelledby="sums" className="space-y-2 rounded-lg border border-border p-4">
      <h2 id="sums" className="text-lg font-bold">
        What it costs
      </h2>
      <dl className="space-y-2 text-sm">
        <Row term={itemsIn(order.units)}>{formatPaise(order.goodsPaise)}</Row>
        {order.discountPaise > 0 && (
          <Row term={coupon ? `Discount, coupon ${coupon}` : 'Discount'}>
            -{formatPaise(order.discountPaise)}
          </Row>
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
  )
}

/** Where the parcel goes, as the address was when the order was placed. */
export function DeliverTo({ order }: { order: Pick<ShownOrder, 'deliverTo'> }) {
  return (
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
  )
}

/**
 * The parcel of an order that left the shop (#149): its courier and tracking number, whether it was delivered (#150),
 * and the courier's page of it, which opens in a new tab, so that the order stays open behind it. With `replacement`,
 * the parcel of the replacement of a returned order (#435), on its way until the order is replaced. The admin's page
 * puts its own buttons below, such as "Correct the tracking number" (#453).
 */
export function ParcelOf({
  parcel,
  status,
  follow = 'Follow your parcel',
  replacement = false,
  ewayBill = null,
  children,
}: {
  parcel: Parcel | null | undefined
  /** The order's status, which says whether the parcel was delivered. */
  status: OrderStatus
  /** The words of the link: the shopper's own parcel, or for an admin, the parcel. */
  follow?: string
  /** The replacement's parcel, the second of the order, not the sale's. */
  replacement?: boolean
  /** The number of the e-way bill that it left with (#431), which only the admin's page shows. */
  ewayBill?: string | null
  /** What the admin may do with the parcel, below the link. */
  children?: ReactNode
}) {
  if (!parcel) return null
  const id = replacement ? 'replacement-parcel' : 'parcel'
  return (
    <section aria-labelledby={id} className="space-y-1 rounded-lg border border-border p-4">
      <h2 id={id} className="text-lg font-bold">
        {replacement ? 'The replacement' : 'The parcel'}
      </h2>
      <p className="text-sm wrap-anywhere">{parcelInWords(parcel, status, replacement)}</p>
      {ewayBill && <p className="text-sm">E-way bill {readableEwayBill(ewayBill)}</p>}
      {parcel.trackingLink && (
        <a
          href={parcel.trackingLink}
          target="_blank"
          rel="noopener noreferrer"
          className={`inline-flex min-h-11 min-w-11 items-center ${LINK}`}
        >
          {follow} <span className="sr-only">(opens in a new tab)</span>
        </a>
      )}
      {children}
    </section>
  )
}

/** One line as it was bought. No link: the product may have changed or gone since. */
function Line({ line }: { line: OrderLine }) {
  return (
    <li className="flex gap-3 p-4">
      <LinePicture line={line} />
      <div className="min-w-0 grow space-y-1">
        <p className="text-xs tracking-wide text-muted-foreground uppercase">{line.brand}</p>
        <p className="font-medium wrap-anywhere">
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

/** How large a line's picture stands: in a list of lines, on a card of a phone, or in a row of a table (#424). */
const PICTURE_SIZES = {
  large: { sizes: '64px', box: 'size-16' },
  medium: { sizes: '48px', box: 'size-12' },
  small: { sizes: '40px', box: 'size-10' },
}

/** The picture that the checkout showed, or an empty square of its size. The name beside it says what it is. */
export function LinePicture({
  line,
  size = 'large',
}: {
  line: Pick<OrderLine, 'picture'>
  size?: keyof typeof PICTURE_SIZES
}) {
  const { sizes, box } = PICTURE_SIZES[size]
  return line.picture ? (
    <ProductPicture
      files={line.picture.files}
      alt=""
      sizes={sizes}
      className={`${box} shrink-0 rounded-md border border-border`}
    />
  ) : (
    <div className={`${box} shrink-0 rounded-md border border-border`} />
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
