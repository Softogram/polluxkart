import type { components } from '@/lib/api/schema'
import { readableDay } from '@/lib/dates'
import { averageInWords, filledBy, reviewsInWords, starsInWords } from '@/lib/review-words'
import type { ReviewPage } from '@/lib/reviews'
import { MoreReviews } from './MoreReviews'
import { MyReview } from './MyReview'
import { ReviewCard } from './ReviewCard'
import { Stars } from './Stars'

/**
 * The reviews of a product's page, the same for everybody: the sums and the newest ten that are published. Then the
 * visitor's own review, which their browser asks for. Nothing is made up: without a published review there is no
 * star and no number.
 *
 * @param page undefined when the API could not answer
 */
export function Reviews({ product, page }: { product: string; page: ReviewPage | undefined }) {
  return (
    <div className="space-y-6">
      {page === undefined ? (
        <p className="text-sm text-muted-foreground">
          We could not load the reviews just now. Open the page again in a moment to see them.
        </p>
      ) : page.summary ? (
        <Summary summary={page.summary} />
      ) : (
        <p>No reviews yet.</p>
      )}
      <MyReview product={product} />
      {page && page.items.length > 0 && (
        <div className="space-y-4">
          {page.items.map((item) => (
            <ReviewCard key={item.id} item={item} day={readableDay(item.publishedAt)} />
          ))}
        </div>
      )}
      {page?.nextCursor && <MoreReviews product={product} cursor={page.nextCursor} />}
    </div>
  )
}

function Summary({ summary }: { summary: components['schemas']['ReviewSummary'] }) {
  const { count, averageTenths, perStar } = summary
  return (
    <div className="space-y-3">
      <p className="text-lg font-semibold">
        <Stars filled={filledBy(averageTenths)}>
          {`${averageInWords(averageTenths)} out of 5, from ${reviewsInWords(count)}`}
        </Stars>
      </p>
      <ul aria-label="Reviews by their stars" className="space-y-1 text-sm">
        {[5, 4, 3, 2, 1].map((stars) => (
          <li key={stars}>
            {starsInWords(stars)}: {(perStar[stars - 1] ?? 0).toLocaleString('en-IN')}
          </li>
        ))}
      </ul>
    </div>
  )
}
