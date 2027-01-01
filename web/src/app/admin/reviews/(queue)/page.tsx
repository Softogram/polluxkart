import { MessageSquareText } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { redirect } from 'next/navigation'
import { Stars } from '@/components/review/Stars'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { starsInWords } from '@/lib/review-words'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box, Columns } from '../../Look'
import { PageTitle } from '../../PageTitle'
import {
  EVERY,
  moreInWords,
  productOf,
  reviewPage,
  waitingInWords,
  type AdminReview,
} from '../words'
import { DecideHere } from './DecideHere'

export const metadata: Metadata = {
  title: 'Reviews',
  description: `The reviews of shoppers of ${SHOP_NAME} that wait, one at a time, to publish each one or say why not.`,
}

/** The review at the head of the queue, and the next ones beside it. */
const SHOWN = 6

/**
 * The reviews that wait, one at a time (#161, look B of #428): the one that waited longest, whole, with the decision
 * right below it, and the next ones at the right. Everything in a review was typed by a shopper and stands here as
 * letters, never as HTML. An address with filters is of the list of every review, which it opens, so that no old link
 * breaks.
 */
export default async function ReviewsPage({ searchParams }: PageProps<'/admin/reviews'>) {
  const asked = new URLSearchParams(
    Object.entries(await searchParams).flatMap(([name, value]) =>
      (Array.isArray(value) ? value : [value ?? '']).map((one) => [name, one]),
    ),
  )
  if (asked.size > 0) redirect(`${EVERY}?${asked}`)

  let found
  try {
    found = await unwrap(
      serverApi.GET('/api/v1/admin/reviews', {
        params: { query: { status: 'PENDING', sort: 'OLDEST', page: 1, size: SHOWN } },
      }),
    )
  } catch (error) {
    return <PageFailed error={error} page="/admin/reviews" />
  }

  const [first, ...next] = found.items
  const everyReview = (
    <Link href={EVERY} className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}>
      Every review
    </Link>
  )
  if (!first) {
    return (
      <AdminFrame>
        <PageTitle title="Reviews" aside={everyReview} />
        <Empty
          icon={MessageSquareText}
          title="No review waits to be checked"
          next={{ href: EVERY, text: 'See every review' }}
        >
          A review shows up here when a shopper writes it or changes it.
        </Empty>
      </AdminFrame>
    )
  }

  const more = found.totalItems - 1
  return (
    <AdminFrame>
      <PageTitle title="Reviews" line={waitingInWords(found.totalItems)} aside={everyReview} />
      <Columns
        side={
          <section aria-labelledby="more" className="space-y-3">
            <h2 id="more" className="font-heading text-lg font-semibold">
              {more === 0 ? 'No other review waits' : moreInWords(more)}
            </h2>
            {next.length > 0 && (
              <ol
                aria-labelledby="more"
                className="divide-y divide-border rounded-xl border border-border bg-card"
              >
                {next.map((review) => (
                  <li key={review.id} className="space-y-0.5 p-4 text-sm wrap-anywhere">
                    <TextLink href={reviewPage(review.id)} standsAlone>
                      {review.title}
                    </TextLink>
                    <p>{productOf(review)}</p>
                    <p className="text-muted-foreground">{`${starsInWords(review.rating)} out of 5`}</p>
                  </li>
                ))}
              </ol>
            )}
            {more > next.length && (
              <TextLink href={`${EVERY}?status=PENDING`} standsAlone>
                See every review that waits
              </TextLink>
            )}
          </section>
        }
      >
        <Whole review={first} />
        <DecideHere review={first} />
      </Columns>
    </AdminFrame>
  )
}

/** The review at the head of the queue, whole, with its line breaks. */
function Whole({ review }: { review: AdminReview }) {
  return (
    <Box label="The review">
      <div className="space-y-1 border-b border-border pb-4 text-sm">
        <p className="text-base font-semibold wrap-anywhere">{productOf(review)}</p>
        <p className="wrap-anywhere">{`${review.version || 'The only version'}. Bought in this shop.`}</p>
      </div>
      <article aria-labelledby="title" className="space-y-2">
        <Stars filled={review.rating}>{`${starsInWords(review.rating)} out of 5`}</Stars>
        <h2 id="title" className="font-heading text-lg font-semibold break-words">
          {review.title}
        </h2>
        <p className="break-words whitespace-pre-line">{review.text}</p>
      </article>
      <p className="text-sm text-muted-foreground wrap-anywhere">
        {`Shown as ${review.shownAs}, sent ${readableMoment(review.changedAt)}`}
      </p>
      <TextLink href={reviewPage(review.id)} standsAlone>
        Everything about this review
      </TextLink>
    </Box>
  )
}
