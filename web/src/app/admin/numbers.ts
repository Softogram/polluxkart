import type { Route } from 'next'
import { cache } from 'react'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { serverApi } from '@/lib/api/server'
import { readableDay } from '@/lib/dates'

/**
 * The numbers of the orders on the dashboard (#163), from one reading of the API: what waits to be packed, and the
 * orders placed today and in the last seven days by where each stands now.
 */
export type OrderSummary = components['schemas']['AdminOrderSummaryView']

/** The orders placed from one day to another, in India, both counted in full. */
export type Placed = OrderSummary['placedToday']

/** The orders of one status in a period. */
export type PlacedByStatus = Placed['byStatus'][number]

/** One call, however many orders the shop has, and one for the frame and the page together (#424). */
export const readOrderSummary = cache((): Promise<OrderSummary> =>
  unwrap(serverApi.GET('/api/v1/admin/orders/summary')),
)

/** The reviews that wait to be checked (#161): their count, and the one that waited longest. */
export type WaitingReviews = components['schemas']['AdminReviewListView']

/** One call: the first page of the queue, of one review, carries the count of all. One for the frame and the page. */
export const readWaitingReviews = cache((): Promise<WaitingReviews> =>
  unwrap(
    serverApi.GET('/api/v1/admin/reviews', { params: { query: { status: 'PENDING', size: 1 } } }),
  ),
)

/** Who is signed in, one call for the frame and the page. */
export const readAccount = cache(() => unwrap(serverApi.GET('/api/v1/me')))

/**
 * The list of orders that a number of a period counts: the orders placed from its first to its last day, of one
 * status when it names one. The filters are those of the list (#147), sorted by name as `pageWith` writes them, so
 * that one list has one address.
 */
export function listOf(
  period: Pick<Placed, 'from' | 'to'>,
  status?: PlacedByStatus['status'],
): Route {
  const filters = new URLSearchParams({ from: period.from })
  if (status) filters.set('status', status)
  filters.set('to', period.to)
  return `/admin/orders?${filters}` as Route
}

/** Of the orders to pack (`TO_PACK`), those that the courier collects cash for at the door, the oldest first. */
export const TO_PACK_IN_CASH =
  '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED' as Route

/** The packed orders, which wait for the courier, the oldest first (#424). */
export const PACKED = '/admin/orders?sort=OLDEST&status=PACKED' as Route

/** The delivered orders in cash whose cash has not come from the courier, the oldest first (#424). */
export const CASH_TO_COME =
  '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=DELIVERED' as Route

/** A count with its word, such as "1 order" or "1,234 orders", with Indian digit grouping. */
export function countOf(count: number, one: string, many: string): string {
  return `${count.toLocaleString('en-IN')} ${count === 1 ? one : many}`
}

/** A day of the API, such as 2026-12-23, as "23 December 2026". Noon in India is that day everywhere. */
function dayOf(day: string): string {
  return readableDay(`${day}T12:00:00+05:30`)
}

/**
 * The days of a period in words: "23 December 2026" for one day, and "17 to 23 December 2026",
 * "28 November to 4 December 2026" or "29 December 2026 to 4 January 2027" for more.
 */
export function daysOf({ from, to }: Pick<Placed, 'from' | 'to'>): string {
  const last = dayOf(to)
  if (from === to) return last
  const [first, firstMonth, firstYear] = dayOf(from).split(' ')
  const [, lastMonth, lastYear] = last.split(' ')
  if (firstYear !== lastYear) return `${dayOf(from)} to ${last}`
  if (firstMonth !== lastMonth) return `${first} ${firstMonth} to ${last}`
  return `${first} to ${last}`
}

/** What the value of a period counts, in one sentence, so that nobody reads it as the shop's income. */
export const WHAT_THE_VALUE_COUNTS =
  'The value is what the shoppers pay for these orders, GST and delivery included, as each was placed. Orders that are not paid yet, or were cancelled since, are in it, each in its own row.'
