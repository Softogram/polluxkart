import type { Route } from 'next'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import type { components } from '@/lib/api/schema'
import { readableMoment } from '@/lib/dates'
import { REASONS } from '@/lib/review-words'

/** One review with what admins decided (#161), and one page of them. */
export type AdminReview = components['schemas']['AdminReviewView']
export type AdminReviewList = components['schemas']['AdminReviewListView']
export type ReviewStatus = AdminReview['status']
export type Sort = 'OLDEST' | 'NEWEST'

/** The status of the list: one of the three, or every review. */
export type StatusFilter = ReviewStatus | 'ALL'

/**
 * Every filter of the list "Every review", with the value that it has anyway, as `filtersIn` takes them. The queue,
 * the reviews that wait one at a time, is a page of its own at `/admin/reviews`, and takes no filter (#428).
 */
export const KNOWN = { product: '', status: 'ALL', sort: 'OLDEST', page: '1' }

/** The list of every review, with a status and an order to choose. */
export const EVERY = '/admin/reviews/every'

/** Each status in the words of admins, with the colour of its badge. The word always stands beside the colour. */
export const STATUSES: Record<
  ReviewStatus,
  { word: string; kind: 'warning' | 'success' | 'outline' }
> = {
  PENDING: { word: 'Waiting to be checked', kind: 'warning' },
  PUBLISHED: { word: 'Published', kind: 'success' },
  REJECTED: { word: 'Not published', kind: 'outline' },
}

/** The choices of the filter "Status". */
export const STATUS_FILTERS: Record<StatusFilter, string> = {
  PENDING: 'Waiting to be checked',
  PUBLISHED: 'Published',
  REJECTED: 'Not published',
  ALL: 'Every review',
}

export const SORTS: Record<Sort, string> = {
  OLDEST: 'The oldest first',
  NEWEST: 'The newest first',
}

/** The page of one review. */
export const reviewPage = (id: string): Route => `/admin/reviews/${encodeURIComponent(id)}` as Route

/** The reviews of one product, whatever their status. */
export const reviewsOf = (product: string): Route =>
  `${EVERY}?${new URLSearchParams({ product })}` as Route

/** The same list with another value of one filter, or without it. A new filter begins at the first page. */
export function pageWith(filters: URLSearchParams, name: string, value?: string): Route {
  const others = [...filters].filter(
    ([other]) => other !== name && (name === 'page' || other !== 'page'),
  )
  const kept: [string, string][] =
    value === undefined || value === KNOWN[name as keyof typeof KNOWN]
      ? others
      : [...others, [name, value]]
  // Sorted by name, as filtersIn gives them, so that one list has one address.
  const address = new URLSearchParams(kept.toSorted(([one], [other]) => (one < other ? -1 : 1)))
  return (address.size === 0 ? EVERY : `${EVERY}?${address}`) as Route
}

/**
 * Each filter in words, with the list without it.
 *
 * @param product the name of the product of the filter, or null when catalog no longer knows it
 */
export function inWords(filters: URLSearchParams, product: string | null): ChosenFilter[] {
  const words: Record<string, (value: string) => string> = {
    status: (status) => `Status: ${STATUS_FILTERS[status as StatusFilter] ?? status}`,
    product: () => `The reviews of ${product ?? 'a product that is gone'}`,
    sort: (sort) => SORTS[sort as Sort] ?? sort,
    page: (page) => `Page ${page}`,
  }
  return Object.entries(words).flatMap(([name, textOf]) => {
    const value = filters.get(name)
    return value === null ? [] : { text: textOf(value), without: pageWith(filters, name) }
  })
}

/** "Samsung Galaxy A56", or what stands in its place once catalog no longer knows the product. */
export function productOf(review: Pick<AdminReview, 'product'>): string {
  return review.product
    ? `${review.product.brand} ${review.product.name}`
    : 'A product that is gone'
}

/**
 * Who decided what and when, such as "Not published by Asha, 27 December 2026 at 3:30 pm, because it has abusive,
 * hateful or obscene words." Only for the server, as {@link readableMoment}. An admin whose account was deleted is not
 * in the names.
 */
export function decisionInWords(
  review: Pick<AdminReview, 'status' | 'decidedAt' | 'decidedBy' | 'rejectionReason'>,
  names: ReadonlyMap<string, string>,
): string | null {
  const { status, decidedAt, decidedBy, rejectionReason } = review
  if (status === 'PENDING' || !decidedAt) return null
  const name = decidedBy ? names.get(decidedBy) : undefined
  const by = name ? `by ${name}` : 'by an admin whose account was deleted'
  const done = status === 'PUBLISHED' ? 'Published' : 'Not published'
  const why = rejectionReason ? `, because ${REASONS[rejectionReason].because}` : ''
  return `${done} ${by}, ${readableMoment(decidedAt)}${why}.`
}

/** Under the title of the queue: "4 wait to be checked. The one that waited longest stands first." */
export function waitingInWords(total: number): string {
  if (total === 1) return 'One waits to be checked.'
  return `${total.toLocaleString('en-IN')} wait to be checked. The one that waited longest stands first.`
}

/** Above the others that wait: "3 more wait" or "1 more waits". */
export const moreInWords = (more: number): string =>
  more === 1 ? '1 more waits' : `${more.toLocaleString('en-IN')} more wait`
