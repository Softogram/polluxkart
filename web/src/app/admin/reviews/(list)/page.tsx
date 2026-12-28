import { MessageSquareText } from 'lucide-react'
import type { Metadata } from 'next'
import Form from 'next/form'
import { Stars } from '@/components/review/Stars'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Field, Select } from '@/components/ui/Field'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { reviewsInWords, starsInWords } from '@/lib/review-words'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import {
  inWords,
  KNOWN,
  pageWith,
  productOf,
  reviewPage,
  reviewsOf,
  SORTS,
  STATUS_FILTERS,
  STATUSES,
  type AdminReview,
  type Sort,
  type StatusFilter,
} from '../words'

export const metadata: Metadata = {
  title: 'Reviews',
  description: `The reviews of shoppers of ${SHOP_NAME}, to publish each one or say why not.`,
}

/**
 * The reviews of shoppers (#161): unless the address says otherwise, those that wait, the one that waited longest
 * first. Everything in a review was typed by a shopper and stands here as letters, never as HTML. The list names no
 * account: an admin decides on the words.
 */
export default async function ReviewsPage({ searchParams }: PageProps<'/admin/reviews'>) {
  const filters = filtersIn(await searchParams, KNOWN)
  const status = (filters.get('status') ?? KNOWN.status) as StatusFilter
  const product = filters.get('product')
  let found
  try {
    found = await unwrap(
      serverApi.GET('/api/v1/admin/reviews', {
        params: {
          query: {
            status: status === 'ALL' ? undefined : status,
            product: product ?? undefined,
            sort: (filters.get('sort') as Sort | null) ?? undefined,
            page: Number(filters.get('page') ?? 1),
          },
        },
      }),
    )
  } catch (error) {
    return (
      <PageFailed
        error={error}
        page={filters.size === 0 ? '/admin/reviews' : `/admin/reviews?${filters}`}
      />
    )
  }

  const { items, totalItems } = found
  const sort = (filters.get('sort') as Sort | null) ?? 'OLDEST'
  // Every review of the list is of the product of the filter, and catalog names it.
  const productName = product === null || items[0] === undefined ? null : productOf(items[0])
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Reviews</h1>
      {totalItems === 0 && filters.size === 0 ? (
        <Empty
          icon={MessageSquareText}
          title="No review waits to be checked"
          next={{ href: pageWith(filters, 'status', 'ALL'), text: 'See every review' }}
        >
          A review shows up here when a shopper writes it or changes it.
        </Empty>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            Open a review to publish it, or to say why not. Only the words decide: few stars or a
            complaint are never a reason.
          </p>
          {product !== null && (
            <p className="flex flex-wrap items-baseline gap-x-4">
              <span className="font-medium wrap-anywhere">
                {`The reviews of ${productName ?? 'one product'}`}
              </span>
              <TextLink href={pageWith(filters, 'product')} standsAlone>
                Show every product
              </TextLink>
            </p>
          )}
          <Filters filters={filters} />
          {items.length === 0 ? (
            <NoMatches filters={inWords(filters, productName)} withoutFilters="/admin/reviews" />
          ) : (
            <>
              <p className="text-sm text-muted-foreground">
                {`${totalItems === 1 ? 'One review' : reviewsInWords(totalItems)}, ${SORTS[sort].toLowerCase()}`}
              </p>
              <ol aria-label="Reviews" className="divide-y divide-border">
                {items.map((review) => (
                  <Row key={review.id} review={review} isFiltered={product !== null} />
                ))}
              </ol>
              <Pages
                page={found.page}
                last={found.totalPages}
                addressOf={(page) => pageWith(filters, 'page', String(page))}
              />
            </>
          )}
        </>
      )}
    </AdminFrame>
  )
}

function Filters({ filters }: { filters: URLSearchParams }) {
  const product = filters.get('product')
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/reviews"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-3"
    >
      {product !== null && <input type="hidden" name="product" value={product} />}
      <Field label="Status">
        {(field) => (
          <Select {...field} name="status" defaultValue={filters.get('status') ?? KNOWN.status}>
            {Object.entries(STATUS_FILTERS).map(([value, text]) => (
              <option key={value} value={value}>
                {text}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field label="Order">
        {(field) => (
          <Select {...field} name="sort" defaultValue={filters.get('sort') ?? KNOWN.sort}>
            {Object.entries(SORTS).map(([value, text]) => (
              <option key={value} value={value}>
                {text}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Button type="submit" kind="outline">
        Search
      </Button>
    </Form>
  )
}

/** A review in a few lines: what it says, about what, and where it stands. */
function Row({ review, isFiltered }: { review: AdminReview; isFiltered: boolean }) {
  const { status } = review
  return (
    <li className="space-y-1 py-4 wrap-anywhere">
      <p className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <TextLink href={reviewPage(review.id)} standsAlone>
          {review.title}
        </TextLink>
        <Badge kind={STATUSES[status].kind}>{STATUSES[status].word}</Badge>
      </p>
      <Stars filled={review.rating}>{`${starsInWords(review.rating)} out of 5`}</Stars>
      <p className="line-clamp-3 whitespace-pre-line">{review.text}</p>
      <p className="text-sm text-muted-foreground">
        {`${productOf(review)} · ${review.shownAs} · sent ${readableMoment(review.changedAt)}`}
      </p>
      {!isFiltered && (
        <TextLink href={reviewsOf(review.productId)} standsAlone>
          Only this product
        </TextLink>
      )}
    </li>
  )
}
