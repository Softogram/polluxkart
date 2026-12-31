import { ShoppingBag } from 'lucide-react'
import Link from 'next/link'
import { areaOf, type Area } from './areas'
import { AreaLink } from './AreaLink'
import { reviewsIfAny, summaryIfAny } from './counts'
import { TO_PACK } from './orders/words'

/*
 * The numbers that wait, in the menu of every admin page (#424): the orders to pack, also on the phone's bag, and the
 * reviews to check. Each link with a number is drawn here whole, because its name says the number too, as "Orders, 3
 * to pack". A name made of the area's word and a hidden sentence beside it would get a space before the comma in a
 * browser, which puts a space around every part that is laid out as a block.
 */

/** The orders to pack, and the reviews to check, with what their number counts. */
const ORDERS = { area: areaOf('/admin/orders'), words: 'to pack' }
const REVIEWS = { area: areaOf('/admin/reviews'), words: 'to check' }

/** A name with the number that waits, as "Orders, 3 to pack", or nothing at 0. */
export const withCount = (name: string, count: number, words: string): string | undefined =>
  count === 0 ? undefined : `${name}, ${count.toLocaleString('en-IN')} ${words}`

/** One row of the menu: its icon and its name. */
export function AreaRow({ area }: { area: Area }) {
  return (
    <AreaLink href={area.href}>
      <area.icon aria-hidden className="size-5 shrink-0" />
      <span className="grow">{area.name}</span>
    </AreaLink>
  )
}

/** A row of the menu with its number in a pill, which its name says too; none at 0. */
function CountedRow({ area, count, words }: { area: Area; count: number; words: string }) {
  return (
    <AreaLink href={area.href} label={withCount(area.name, count, words)}>
      <area.icon aria-hidden className="size-5 shrink-0" />
      <span className="grow">{area.name}</span>
      <Pill count={count} />
    </AreaLink>
  )
}

/** The orders in the menu, with the orders to pack, and without a number before it came. */
export const OrdersRow = ({ count = 0 }: { count?: number }) => (
  <CountedRow {...ORDERS} count={count} />
)

/** The reviews in the menu, with the reviews to check, and without a number before it came. */
export const ReviewsRow = ({ count = 0 }: { count?: number }) => (
  <CountedRow {...REVIEWS} count={count} />
)

/** The orders in the menu, with the orders to pack; without a number when there are none or nobody knows. */
export async function OrdersToPack() {
  return <OrdersRow count={(await summaryIfAny())?.toPack.orders ?? 0} />
}

/** The reviews in the menu, with the reviews to check (#161). */
export async function ReviewsToCheck() {
  return <ReviewsRow count={(await reviewsIfAny()) ?? 0} />
}

/** The bag on the phone's bar, which leads to the orders to pack, with their number. */
export function Bag({ count = 0 }: { count?: number }) {
  return (
    <Link
      href={TO_PACK}
      aria-label={withCount('Orders', count, 'to pack') ?? 'Orders'}
      className="relative inline-flex size-11 items-center justify-center rounded-md hover:bg-accent hover:text-accent-foreground"
    >
      <ShoppingBag aria-hidden className="size-5" />
      <Pill count={count} onTheBag />
    </Link>
  )
}

/** The bag with the orders to pack. */
export async function BagToPack() {
  return <Bag count={(await summaryIfAny())?.toPack.orders ?? 0} />
}

/**
 * Teal with dark text, and nothing at 0. The name of its link says the number, so a screen reader skips it. The space
 * before it keeps the visible words "Orders 3", which the name holds word for word, as those who press a link by
 * saying what it shows need; a layout of boxes draws no space there.
 */
export function Pill({ count, onTheBag = false }: { count: number; onTheBag?: boolean }) {
  if (count === 0) return null
  return (
    <>
      {' '}
      <span
        aria-hidden
        className={`inline-flex h-5.5 min-w-5.5 items-center justify-center rounded-full bg-primary px-1.5 text-xs font-semibold text-foreground tabular-nums ${onTheBag ? 'absolute top-0 right-0' : ''}`}
      >
        {count.toLocaleString('en-IN')}
      </span>
    </>
  )
}
