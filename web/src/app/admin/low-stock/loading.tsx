import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../AdminFrame'
import { PageTitle } from '../PageTitle'

/**
 * While every version on sale is looked at, which can take a moment in a large shop, boxes as large as the rule,
 * the tabs and the list, so that nothing jumps.
 */
export default function LoadingLowStock() {
  return (
    <AdminFrame>
      <PageTitle title="Low stock" line="Looking at every version on sale." />
      <Loading what="Loading the versions that run low">
        <div className="space-y-4">
          <Skeleton size="h-24 w-full" />
          <Skeleton size="h-11 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-16 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
