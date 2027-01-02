import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'

/**
 * While every review is on its way, boxes as large as the filters and the rows, so that nothing jumps. Its own, so that
 * the page says "Every review" from its first moment, and not the title of the reviews that wait.
 */
export default function LoadingEveryReview() {
  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/reviews', text: 'Reviews' }]}
        title="Every review"
        line="Open a review to publish it, or to say why not. Only the words decide: few stars or a complaint are never a reason."
      />
      <Loading what="Loading the reviews">
        <div className="space-y-4">
          <Skeleton size="h-24 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-16 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
