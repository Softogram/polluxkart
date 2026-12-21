import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../AdminFrame'

/** While the history is on its way, boxes as large as the filters and the entries, so nothing jumps. */
export default function LoadingHistory() {
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">History of changes</h1>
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
