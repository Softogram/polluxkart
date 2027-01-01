import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { Columns } from '../../Look'
import { PageTitle } from '../../PageTitle'

/**
 * While the review that waited longest is on its way, boxes as large as it and the ones after it (look B of #428), so
 * that nothing jumps. In the group (queue), so that it stands above no other page: a missing review never answers
 * with status 200 first, and "Every review" never opens with the title of this one. A loading page above another
 * shows first while the page below it is still on its way.
 */
export default function LoadingReviews() {
  return (
    <AdminFrame>
      <PageTitle title="Reviews" />
      <Loading what="Loading the reviews">
        <Columns
          side={[1, 2, 3].map((row) => (
            <Skeleton key={row} size="h-16 w-full" />
          ))}
        >
          <Skeleton size="h-72 w-full" />
          <Skeleton size="h-56 w-full" />
        </Columns>
      </Loading>
    </AdminFrame>
  )
}
