import { Loading, Skeleton } from '@/components/states/States'

/** While the cart, or the script of the drawer, is on its way: boxes as large as the sum and two lines. */
export function Waiting() {
  return (
    <Loading what="Loading your cart">
      <div className="space-y-3 pt-2">
        <Skeleton size="h-24 w-full" />
        {[1, 2].map((line) => (
          <Skeleton key={line} size="h-28 w-full" />
        ))}
      </div>
    </Loading>
  )
}
