import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'

/**
 * While the orders are on their way, boxes as large as the list, so that nothing jumps. In the group (list), so
 * that the page of one order has none above it, and a missing order never answers with status 200 first.
 */
export default function LoadingOrders() {
  return (
    <AdminFrame>
      <PageTitle title="Orders" line="Open an order to see whom it goes to and what to pack." />
      <Loading what="Loading the orders">
        <div className="space-y-4">
          <Skeleton size="h-28 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-20 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
