import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'
import { LINE } from './line'

/**
 * While the products are on their way, boxes as large as the tabs, the search and the list, so that nothing jumps.
 * In the group (list), so that a product's own pages have none above them, and a missing product never answers
 * with status 200 first.
 */
export default function LoadingProducts() {
  return (
    <AdminFrame>
      <PageTitle title="Products" line={LINE} />
      <Loading what="Loading the products">
        <div className="space-y-4">
          <Skeleton size="h-11 w-full" />
          <Skeleton size="h-20 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-16 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
