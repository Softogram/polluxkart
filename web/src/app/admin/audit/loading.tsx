import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../AdminFrame'
import { PageTitle } from '../PageTitle'

/** While the history is on its way, boxes as large as the filters and the entries, so nothing jumps. */
export default function LoadingHistory() {
  return (
    <AdminFrame>
      <PageTitle
        title="History of changes"
        line="Who changed what in the shop, and when. Nobody can change or delete what it says."
      />
      <Loading what="Loading the history">
        <div className="space-y-4">
          <Skeleton size="h-20 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-24 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
