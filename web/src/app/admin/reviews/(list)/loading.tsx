import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'

/**
 * While the reviews are on their way, boxes as large as the list, so that nothing jumps. In the group (list), so that
 * the page of one review has none above it, and a missing review never answers with status 200 first.
 */
export default function LoadingReviews() {
  return (
    <AdminFrame>
      <PageTitle title="Reviews" />
      <Loading what="Loading the reviews">
        <div className="space-y-4">
          <Skeleton size="h-20 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-28 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
