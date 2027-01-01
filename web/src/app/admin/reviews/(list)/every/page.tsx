import { MessageSquareText } from 'lucide-react'
import type { Metadata } from 'next'
import Form from 'next/form'
import Link from 'next/link'
import { Stars } from '@/components/review/Stars'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button, buttonStyle } from '@/components/ui/Button'
import { Field, Select } from '@/components/ui/Field'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { reviewsInWords, starsInWords } from '@/lib/review-words'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { CARDS, TABLE, TD, TH } from '../../../Look'
import { PageTitle } from '../../../PageTitle'
import {
  EVERY,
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
} from '../../words'

export const metadata: Metadata = {
  title: 'Every review',
  description: `Every review of the shoppers of ${SHOP_NAME}, with its status, for the people who run it.`,
}

/**
 * Every review (#161, look B of #428), with a status and an order to choose, and the reviews of one product. Everything
 * in a review was typed by a shopper and stands here as letters, never as HTML. The list names no account: an admin
 * decides on the words.
 */
export default async function EveryReviewPage({ searchParams }: PageProps<'/admin/reviews/every'>) {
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
    return <PageFailed error={error} page={filters.size === 0 ? EVERY : `${EVERY}?${filters}`} />
  }

  const { items, totalItems } = found
  const sort = (filters.get('sort') as Sort | null) ?? 'OLDEST'
  // Every review of the list is of the product of the filter, and catalog names it.
  const productName = product === null || items[0] === undefined ? null : productOf(items[0])
  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/reviews', text: 'Reviews' }]}
        title="Every review"
        line="Open a review to publish it, or to say why not. Only the words decide: few stars or a complaint are never a reason."
      />
      {totalItems === 0 && filters.size === 0 ? (
        <Empty
          icon={MessageSquareText}
          title="No review yet"
          next={{ href: '/admin/reviews', text: 'To the reviews that wait' }}
        >
          A review shows up here when a shopper writes it.
        </Empty>
      ) : (
        <>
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
            <NoMatches filters={inWords(filters, productName)} withoutFilters={EVERY} />
          ) : (
            <>
              <p className="text-sm">
                {`${totalItems === 1 ? 'One review' : reviewsInWords(totalItems)}, ${SORTS[sort].toLowerCase()}`}
              </p>
              <Table reviews={items} isFiltered={product !== null} />
              <Cards reviews={items} isFiltered={product !== null} />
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
      action={EVERY}
      role="search"
      className="grid items-end gap-4 rounded-xl border border-border bg-card p-5 sm:grid-cols-3"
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

function Table({ reviews, isFiltered }: { reviews: AdminReview[]; isFiltered: boolean }) {
  return (
    <table className={TABLE}>
      <caption className="sr-only">Reviews</caption>
      <thead>
        <tr>
          {['Review', 'Product', 'Sent', 'Status'].map((head) => (
            <th key={head} scope="col" className={TH}>
              {head}
            </th>
          ))}
          <th scope="col" className={`${TH} text-right`}>
            Open
          </th>
        </tr>
      </thead>
      <tbody>
        {reviews.map((review) => (
          <tr key={review.id}>
            <td className={`${TD} wrap-anywhere`}>
              <span className="block font-semibold">{review.title}</span>
              <Stars filled={review.rating}>{`${starsInWords(review.rating)} out of 5`}</Stars>
              <span className="line-clamp-2 whitespace-pre-line">{review.text}</span>
            </td>
            <td className={`${TD} wrap-anywhere`}>
              <span className="block">{productOf(review)}</span>
              {!isFiltered && (
                <TextLink href={reviewsOf(review.productId)} standsAlone>
                  Only this product
                </TextLink>
              )}
            </td>
            <td className={TD}>
              <span className="block">{readableMoment(review.changedAt)}</span>
              <span className="block text-muted-foreground wrap-anywhere">{`by ${review.shownAs}`}</span>
            </td>
            <td className={TD}>
              <Status review={review} />
            </td>
            <td className={`${TD} text-right`}>
              <OpenLink review={review} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Cards({ reviews, isFiltered }: { reviews: AdminReview[]; isFiltered: boolean }) {
  return (
    <ol aria-label="Reviews" className={CARDS}>
      {reviews.map((review) => (
        <li key={review.id} className="space-y-1 p-4 text-sm wrap-anywhere">
          <p className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span className="font-semibold">{review.title}</span>
            <Status review={review} />
          </p>
          <Stars filled={review.rating}>{`${starsInWords(review.rating)} out of 5`}</Stars>
          <p className="line-clamp-3 whitespace-pre-line">{review.text}</p>
          <p className="text-muted-foreground">
            {`${productOf(review)} · ${review.shownAs} · sent ${readableMoment(review.changedAt)}`}
          </p>
          <div className="flex flex-wrap items-center gap-x-4">
            <OpenLink review={review} />
            {!isFiltered && (
              <TextLink href={reviewsOf(review.productId)} standsAlone>
                Only this product
              </TextLink>
            )}
          </div>
        </li>
      ))}
    </ol>
  )
}

function Status({ review: { status } }: { review: AdminReview }) {
  return <Badge kind={STATUSES[status].kind}>{STATUSES[status].word}</Badge>
}

function OpenLink({ review }: { review: AdminReview }) {
  return (
    <Link href={reviewPage(review.id)} className={buttonStyle({ kind: 'outline' })}>
      Open <span className="sr-only">{review.title}</span>
    </Link>
  )
}
