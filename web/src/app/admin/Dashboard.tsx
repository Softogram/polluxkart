import type { Route } from 'next'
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
  countOf,
  daysOf,
  listOf,
  readOrderSummary,
  readWaitingReviews,
  TO_PACK_IN_CASH,
  WHAT_THE_VALUE_COUNTS,
  type Placed,
} from './numbers'
import { TO_PACK } from './orders/words'

/*
 * The dashboard of the admin area (#163): the numbers that the people who run the shop need for a normal day, each
 * from the shop's own data and each a link to the list that it counts. The orders come from one call and the stock
 * from the reading of /admin/low-stock, each in a boundary of its own on the page, so that one that is slow or fails
 * never hides the other.
 */

/** What waits to be packed, and the orders placed today and in the last seven days, or why they could not come. */
export async function OrderNumbers() {
  let summary
  try {
    summary = await readOrderSummary()
  } catch (error) {
    return (
      <Tile id="orders" title="Orders">
        <TileFailed error={error}>We could not count the orders just now.</TileFailed>
      </Tile>
    )
  }
  const { toPack, placedToday, placedInSevenDays } = summary
  return (
    <>
      <Tile id="to-pack" title="Waiting to be packed">
        {toPack.orders === 0 ? (
          <p>No order waits to be packed.</p>
        ) : (
          <>
            <Figure link={{ href: TO_PACK, text: countOf(toPack.orders, 'order', 'orders') }} />
            {toPack.inCash === 0 ? (
              <p className="text-sm">None of them is paid in cash.</p>
            ) : (
              <Figure
                link={{
                  href: TO_PACK_IN_CASH,
                  text: `${toPack.inCash.toLocaleString('en-IN')} paid in cash`,
                }}
                value={`${formatPaise(toPack.cashToCollectPaise)} to collect`}
                isSmall
              />
            )}
          </>
        )}
        <About>
          Confirmed orders: paid online, or to be paid in cash at the door. Their list shows the
          oldest first.
        </About>
      </Tile>
      <PlacedTile id="placed-today" title="Placed today" period={placedToday} nothing="today" />
      <PlacedTile
        id="placed-in-seven-days"
        title="Placed in the last 7 days"
        period={placedInSevenDays}
        nothing="in these seven days"
      />
    </>
  )
}

/** The orders placed in a period, with their value, and the same orders by where each stands now. */
function PlacedTile(props: { id: string; title: string; period: Placed; nothing: string }) {
  const { id, title, period, nothing } = props
  return (
    <Tile id={id} title={title} days={daysOf(period)}>
      {period.orders === 0 ? (
        <p>{`No order was placed ${nothing}.`}</p>
      ) : (
        <>
          <Figure
            link={{ href: listOf(period), text: countOf(period.orders, 'order', 'orders') }}
            value={formatPaise(period.totalPaise)}
          />
          <table className="w-full text-sm">
            <caption className="sr-only">{`The same orders by where each stands now`}</caption>
            <thead>
              <tr className="border-b border-border text-left text-muted-foreground">
                <th scope="col" className="py-1 font-medium">
                  Where they stand now
                </th>
                <th scope="col" className="py-1 text-right font-medium">
                  Orders
                </th>
                <th scope="col" className="py-1 pl-4 text-right font-medium">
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
          <About>{WHAT_THE_VALUE_COUNTS}</About>
        </>
      )}
    </Tile>
  )
}

/** The versions on sale that run low, as /admin/low-stock counts them, or why they could not come. */
export async function StockNumbers() {
  let found
  try {
    found = await readLowStock()
  } catch (error) {
    return (
      <Tile id="low-stock" title="Low stock">
        <TileFailed error={error}>We could not count the stock just now.</TileFailed>
      </Tile>
    )
  }
  const { limit, low, looked, isCut } = found
  return (
    <Tile id="low-stock" title="Low stock">
      {looked === 0 ? (
        <p>Nothing is on sale yet.</p>
      ) : low.length === 0 ? (
        <p>Nothing runs low.</p>
      ) : (
        <>
          <Figure
            link={{ href: '/admin/low-stock', text: countOf(low.length, 'version', 'versions') }}
          />
          <p className="text-sm">{summaryOf(low)}</p>
        </>
      )}
      {isCut && (
        <p className="text-sm">
          {`Only the first ${MOST_LOOKED_AT.toLocaleString('en-IN')} versions on sale were looked at, so more may run low.`}
        </p>
      )}
      <About>
        {`A version runs low when ${fewerThan(limit.units)} can still be sold: the units in the shop, without those held for orders.`}
      </About>
    </Tile>
  )
}

/** The reviews that wait to be checked (#161), with the day of the one that waited longest, or why they could not come. */
export async function ReviewNumbers() {
  let found
  try {
    found = await readWaitingReviews()
  } catch (error) {
    return (
      <Tile id="reviews" title="Reviews waiting">
        <TileFailed error={error}>We could not count the reviews just now.</TileFailed>
      </Tile>
    )
  }
  const oldest = found.items[0]
  return (
    <Tile id="reviews" title="Reviews waiting">
      {found.totalItems === 0 || oldest === undefined ? (
        <p>No review waits to be checked.</p>
      ) : (
        <>
          <Figure
            link={{ href: '/admin/reviews', text: countOf(found.totalItems, 'review', 'reviews') }}
          />
          <p className="text-sm">{`The oldest waits since ${readableDay(oldest.changedAt)}.`}</p>
        </>
      )}
      <About>
        Nobody else reads a review until an admin publishes it. Few stars or a complaint are never a
        reason not to.
      </About>
    </Tile>
  )
}

/** While the orders are counted: boxes as large as their three tiles. */
export function OrderNumbersLoading() {
  return <TilesLoading what="Counting the orders" tiles={3} />
}

/** While the stock is counted. */
export function StockNumbersLoading() {
  return <TilesLoading what="Counting the stock" tiles={1} />
}

/** While the reviews are counted. */
export function ReviewNumbersLoading() {
  return <TilesLoading what="Counting the reviews" tiles={1} />
}

/**
 * Boxes in the place of tiles. They stand in the grid of the dashboard themselves, so that nothing moves when the
 * tiles come, and the words for screen readers take no place of their own.
 */
function TilesLoading({ what, tiles }: { what: string; tiles: number }) {
  return (
    <>
      <p role="status" className="sr-only">
        {what}
      </p>
      {Array.from({ length: tiles }, (_, index) => (
        <Skeleton key={index} size="h-56 w-full" />
      ))}
    </>
  )
}

function Tile(props: { id: string; title: string; days?: string; children: ReactNode }) {
  const { id, title, days, children } = props
  return (
    <section aria-labelledby={id} className="space-y-3 rounded-lg border border-border p-4">
      <div>
        <h2 id={id} className="text-lg font-semibold">
          {title}
        </h2>
        {days && <p className="text-sm text-muted-foreground">{days}</p>}
      </div>
      {children}
    </section>
  )
}

/**
 * A number with the list that it counts, and the value of that list on the right. The digits are all as wide, so
 * that numbers one below the other line up.
 */
function Figure(props: { link: { href: Route; text: string }; value?: string; isSmall?: boolean }) {
  const { link, value, isSmall } = props
  return (
    <p
      className={`flex flex-wrap items-baseline justify-between gap-x-4 tabular-nums ${isSmall ? 'text-base' : 'text-2xl font-bold'}`}
    >
      <TextLink href={link.href} standsAlone>
        {link.text}
      </TextLink>
      {value && <span className="ml-auto">{value}</span>}
    </p>
  )
}

function About({ children }: { children: ReactNode }) {
  return <p className="text-xs text-muted-foreground">{children}</p>
}

/**
 * A tile whose numbers did not come: what happened, with the reference of the request when the API gave one. A
 * mistake of our own says only that something went wrong, and is written down for us.
 */
function TileFailed({ error, children }: { error: unknown; children: ReactNode }) {
  const isApi = error instanceof ApiError
  if (!isApi || error.status === 0 || error.status >= 500) console.error(error)
  return (
    <Failed reference={isApi ? error.requestId : null}>
      {children} {isApi ? explain(error) : GENERAL}
    </Failed>
  )
}
