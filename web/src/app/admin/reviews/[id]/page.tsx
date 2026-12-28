import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
import { Stars } from '@/components/review/Stars'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { starsInWords } from '@/lib/review-words'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import {
  decisionInWords,
  productOf,
  reviewPage,
  reviewsOf,
  STATUSES,
  type AdminReview,
} from '../words'
import { Decide } from './Decide'

export const metadata: Metadata = {
  title: 'A review',
  description: `One review of a shopper of ${SHOP_NAME}, to publish it or say why not.`,
}

/**
 * One review, whole (#161), with what admins decided and the buttons to decide. Everything that the shopper typed
 * stands here as letters, never as HTML, with its line breaks. An admin never changes the words. There is no loading
 * page above it, so a review that does not exist never answers with status 200 first.
 */
export default async function ReviewPage({ params }: PageProps<'/admin/reviews/[id]'>) {
  const { id } = await params
  let review: AdminReview
  let names: ReadonlyMap<string, string> = new Map()
  try {
    review = await unwrap(serverApi.GET('/api/v1/admin/reviews/{id}', { params: { path: { id } } }))
    if (review.decidedBy) {
      // An account that was deleted is not in the answer.
      const named = await unwrap(
        serverApi.GET('/api/v1/admin/users/names', {
          params: { query: { id: [review.decidedBy] } },
        }),
      )
      names = new Map(named.items.map(({ id: account, name }) => [account, name]))
    }
  } catch (error) {
    return <PageFailed error={error} page={reviewPage(id)} />
  }
  const { status, product } = review
  const decision = decisionInWords(review, names)

  return (
    <AdminFrame>
      <TextLink href="/admin/reviews" standsAlone>
        The reviews that wait
      </TextLink>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <h1 className="text-2xl font-bold wrap-anywhere">{`Review of ${productOf(review)}`}</h1>
        <Badge kind={STATUSES[status].kind}>{STATUSES[status].word}</Badge>
      </div>
      {decision && <p>{decision}</p>}

      <article aria-labelledby="title" className="space-y-2 rounded-lg border border-border p-4">
        <Stars filled={review.rating}>{`${starsInWords(review.rating)} out of 5`}</Stars>
        <h2 id="title" className="text-lg font-semibold break-words">
          {review.title}
        </h2>
        <p className="break-words whitespace-pre-line">{review.text}</p>
      </article>

      <Decide review={review} />

      <dl className="space-y-3">
        <Detail term="Shown as">{review.shownAs}</Detail>
        <Detail term="Version bought">{review.version || 'The only version'}</Detail>
        <Detail term="Written">{readableMoment(review.writtenAt)}</Detail>
        {review.changedAt !== review.writtenAt && (
          <Detail term="Last changed">{readableMoment(review.changedAt)}</Detail>
        )}
        <Detail term="Product">
          {product ? (
            <span className="flex flex-wrap gap-x-6">
              <TextLink href={`/p/${product.slug}` as Route} standsAlone>
                Its page in the shop
              </TextLink>
              <TextLink href={`/admin/products/${product.id}` as Route} standsAlone>
                Its page in admin
              </TextLink>
              <TextLink href={reviewsOf(review.productId)} standsAlone>
                Its reviews
              </TextLink>
            </span>
          ) : (
            'Catalog no longer knows it.'
          )}
        </Detail>
      </dl>
    </AdminFrame>
  )
}

function Detail({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div className="sm:flex sm:gap-6">
      <dt className="font-medium sm:w-40 sm:shrink-0">{term}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}
