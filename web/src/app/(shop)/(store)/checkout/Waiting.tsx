import { Loading, Skeleton } from '@/components/states/States'

/** Boxes as large as the checkout, while it is on its way, so nothing jumps. */
export function Waiting() {
  return (
    <Loading what="Loading your checkout">
      <div className="grid items-start gap-6 lg:grid-cols-3">
        <div className="space-y-3 lg:col-span-2">
          <Skeleton size="h-40 w-full" />
          <Skeleton size="h-24 w-full" />
        </div>
        <Skeleton size="h-40 w-full" />
      </div>
    </Loading>
  )
}
