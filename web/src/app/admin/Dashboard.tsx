import {
  ChevronRight,
  HandCoins,
  MessageSquareText,
  PackageMinus,
  PackageOpen,
  Truck,
  type LucideIcon,
} from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { Failed } from '@/components/states/Failed'
import { Skeleton } from '@/components/states/States'
import { TextLink } from '@/components/ui/TextLink'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { GENERAL } from '@/lib/api/general'
import { readableDay } from '@/lib/dates'
import { formatPaise } from '@/lib/format'
import { fewerThan, summaryOf } from '@/lib/low-stock'
import { STATUSES } from '@/lib/orders'
import { MOST_LOOKED_AT, readLowStock } from './low-stock/read'
import {
  CASH_TO_COME,
  countOf,
  daysOf,
  listOf,
  PACKED,
  readWaitingReviews,
  WHAT_THE_VALUE_COUNTS,
  type OrderSummary,
  type Placed,
} from './numbers'
import { TO_PACK } from './orders/words'

/*
 * The start page of the admin area in look B (#163, #424): one list of what waits, each line a number of the shop's
 * own data that leads to the list that it counts, and the orders placed today and in the last seven days. The orders
 * come from one call, the reviews from another and the stock from the reading of /admin/low-stock, each in a part of
 * its own on the page, so that one that is slow or fails never hides the others.
 */

/** The numbers of the orders, read once for the parts that show them. */
type Summary = { summary: Promise<OrderSummary> }

/** The three lines of the orders that wait: to pack, for the courier, and whose cash has not come. */
export async function OrdersWaiting(props: Summary) {
  let summary
  try {
    summary = await props.summary
  } catch (error) {
    return (
      <LineFailed icon={PackageOpen} error={error}>
        We could not count the orders just now.
      </LineFailed>
    )
  }
  const { toPack, packed, cashToCome } = summary
  return (
    <>
      <Line
        icon={PackageOpen}
        link={{ href: TO_PACK, text: countOf(toPack.orders, 'order to pack', 'orders to pack') }}
      >
        {toPack.inCash === 0
          ? 'None of them is paid in cash. The oldest first.'
          : `${toPack.inCash === 1 ? '1 of them is' : `${toPack.inCash.toLocaleString('en-IN')} of them are`} paid in cash: ${formatPaise(toPack.cashToCollectPaise)} to collect at the door. The oldest first.`}
      </Line>
      <Line
        icon={Truck}
        link={{
          href: PACKED,
          text: countOf(
            packed.orders,
            'order packed, for the courier',
            'orders packed, for the courier',
          ),
        }}
      >
        Packed and not shipped yet. The oldest first.
      </Line>
      <Line
        icon={HandCoins}
        link={{
          href: CASH_TO_COME,
          text: countOf(
            cashToCome.orders,
            'delivered order whose cash has not come',
            'delivered orders whose cash has not come',
          ),
        }}
      >
        {cashToCome.orders === 0
          ? 'The courier owes the shop no cash of a delivered order.'
          : `${formatPaise(cashToCome.totalPaise)} that the courier collected at the door. The oldest first.`}
      </Line>
    </>
  )
}

/** The reviews that wait to be checked (#161), with the day of the one that waited longest. */
export async function ReviewsWaiting() {
  let found
  try {
    found = await readWaitingReviews()
  } catch (error) {
    return (
      <LineFailed icon={MessageSquareText} error={error}>
        We could not count the reviews just now.
      </LineFailed>
    )
  }
  const oldest = found.items[0]
  return (
    <Line
      icon={MessageSquareText}
      link={{
        href: '/admin/reviews',
        text: countOf(found.totalItems, 'review to check', 'reviews to check'),
      }}
    >
      {found.totalItems === 0 || oldest === undefined
        ? 'Nobody else reads a review until an admin publishes it.'
        : `The oldest waits since ${readableDay(oldest.changedAt)}.`}
    </Line>
  )
}

/** The versions on sale that run low, as /admin/low-stock counts them. */
export async function StockWaiting() {
  let found
  try {
    found = await readLowStock()
  } catch (error) {
    return (
      <LineFailed icon={PackageMinus} error={error}>
        We could not count the stock just now.
      </LineFailed>
    )
  }
  const { limit, low, looked, isCut } = found
  return (
    <Line
      icon={PackageMinus}
      link={{
        href: '/admin/low-stock',
        text: countOf(low.length, 'version runs low', 'versions run low'),
      }}
    >
      {looked === 0
        ? 'Nothing is on sale yet.'
        : `${low.length === 0 ? '' : `${summaryOf(low)} `}A version runs low when ${fewerThan(limit.units)} can still be sold.`}
      {isCut &&
        ` Only the first ${MOST_LOOKED_AT.toLocaleString('en-IN')} versions on sale were looked at, so more may run low.`}
    </Line>
  )
}

/** The orders placed today and in the last seven days, beside each other on a laptop. */
export async function OrdersPlaced(props: Summary) {
  let summary
  try {
    summary = await props.summary
  } catch (error) {
    return <PlacedFailed error={error} />
  }
  return (
    <>
      <div className="grid gap-5 md:grid-cols-2">
        <Period id="placed-today" title="Today" period={summary.placedToday} nothing="today" />
        <Period
          id="placed-in-seven-days"
          title="The last 7 days"
          period={summary.placedInSevenDays}
          nothing="in these seven days"
        />
      </div>
      <p className="text-sm text-muted-foreground">{WHAT_THE_VALUE_COUNTS}</p>
    </>
  )
}

/** The orders placed in a period, with their value, and the same orders by where each stands now. */
function Period(props: { id: string; title: string; period: Placed; nothing: string }) {
  const { id, title, period, nothing } = props
  return (
    <section aria-labelledby={id} className="space-y-3 rounded-xl border border-border bg-card p-5">
      <div>
        <h3 id={id} className="font-heading text-lg font-semibold">
          {title}
        </h3>
        <p className="text-sm text-muted-foreground">{daysOf(period)}</p>
      </div>
      {period.orders === 0 ? (
        <p>{`No order was placed ${nothing}.`}</p>
      ) : (
        <>
          <p className="flex flex-wrap items-baseline justify-between gap-x-4 text-2xl font-bold tabular-nums">
            <TextLink href={listOf(period)} standsAlone>
              {countOf(period.orders, 'order', 'orders')}
            </TextLink>
            <span className="ml-auto">{formatPaise(period.totalPaise)}</span>
          </p>
          <table className="w-full text-sm">
            <caption className="sr-only">The same orders by where each stands now</caption>
            <thead>
              <tr className="border-b border-border text-left">
                <th scope="col" className="py-2 font-semibold">
                  Where they stand now
                </th>
                <th scope="col" className="py-2 text-right font-semibold">
                  Orders
                </th>
                <th scope="col" className="py-2 pl-4 text-right font-semibold">
                  Value
                </th>
              </tr>
            </thead>
            <tbody>
              {period.byStatus.map(({ status, orders, totalPaise }) => (
                <tr key={status} className="border-b border-border last:border-0">
                  <th scope="row" className="text-left font-normal">
                    <TextLink href={listOf(period, status)} standsAlone>
                      {STATUSES[status].word}
                    </TextLink>
                  </th>
                  <td className="text-right tabular-nums">{orders.toLocaleString('en-IN')}</td>
                  <td className="pl-4 text-right whitespace-nowrap tabular-nums">
                    {formatPaise(totalPaise)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  )
}

/**
 * One line of what waits: its icon in a round sage sign, its number with its words as the link to its list, and a
 * sentence below. The whole line can be pressed; the link alone is what a screen reader names.
 */
function Line(props: {
  icon: LucideIcon
  link: { href: Route; text: string }
  children: ReactNode
}) {
  const { icon: Icon, link, children } = props
  return (
    <li className="relative flex items-center gap-4 px-4 py-4 hover:bg-muted sm:px-5">
      <Sign icon={Icon} />
      <div className="min-w-0 grow space-y-1">
        <p>
          <Link
            href={link.href}
            className="font-heading text-lg font-semibold text-foreground underline decoration-primary-dark underline-offset-4 before:absolute before:inset-0 sm:text-xl"
          >
            {link.text}
          </Link>
        </p>
        <p className="text-sm">{children}</p>
      </div>
      <ChevronRight aria-hidden className="size-5 shrink-0" />
    </li>
  )
}

function Sign({ icon: Icon }: { icon: LucideIcon }) {
  return (
    <span className="inline-flex shrink-0 rounded-full bg-secondary p-3 text-secondary-foreground">
      <Icon aria-hidden className="size-6" />
    </span>
  )
}

/**
 * A line whose number did not come: what happened, with the reference of the request when the API gave one. A
 * mistake of our own says only that something went wrong, and is written down for us.
 */
function LineFailed(props: { icon: LucideIcon; error: unknown; children: ReactNode }) {
  const { icon, error, children } = props
  return (
    <li className="flex items-start gap-4 px-4 py-4 sm:px-5">
      <Sign icon={icon} />
      <div className="min-w-0 grow">
        <Why error={error}>{children}</Why>
      </div>
    </li>
  )
}

function PlacedFailed({ error }: { error: unknown }) {
  return (
    <div className="rounded-xl border border-border bg-card p-5">
      <Why error={error}>We could not count the orders placed just now.</Why>
    </div>
  )
}

function Why({ error, children }: { error: unknown; children: ReactNode }) {
  const isApi = error instanceof ApiError
  if (!isApi || error.status === 0 || error.status >= 500) console.error(error)
  return (
    <Failed reference={isApi ? error.requestId : null}>
      {children} {isApi ? explain(error) : GENERAL}
    </Failed>
  )
}

/**
 * Lines of grey boxes in the place of lines that are being counted, as high as they will be, so that nothing moves
 * when they come. The words for screen readers take no place of their own.
 */
export function LinesLoading({ what, lines }: { what: string; lines: number }) {
  return Array.from({ length: lines }, (_, index) => (
    <li key={index} className="flex items-center gap-4 px-4 py-4 sm:px-5">
      {index === 0 && (
        <span role="status" className="sr-only">
          {what}
        </span>
      )}
      <Skeleton size="size-12 shrink-0 rounded-full" />
      <div className="grow space-y-2">
        <Skeleton size="h-6 w-2/3" />
        <Skeleton size="h-4 w-1/2" />
      </div>
    </li>
  ))
}

/** Two boxes in the place of the orders placed. */
export function PlacedLoading() {
  return (
    <div className="grid gap-5 md:grid-cols-2">
      <span role="status" className="sr-only">
        Counting the orders placed
      </span>
      <Skeleton size="h-64 w-full rounded-xl" />
      <Skeleton size="h-64 w-full rounded-xl" />
    </div>
  )
}
