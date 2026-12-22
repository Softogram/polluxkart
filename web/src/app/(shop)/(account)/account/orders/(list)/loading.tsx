import { Loading, Skeleton } from '@/components/states/States'

/** While the orders are on their way, boxes as large as the heading and the first orders, so that nothing jumps. */
export default function LoadingOrders() {
  return (
    <main className="mx-auto max-w-3xl space-y-6 px-4 py-8">
      <h1 className="text-2xl font-bold">Your orders</h1>
      <Loading what="Loading your orders">
        <div className="space-y-4">
          <Skeleton size="h-5 w-48" />
          {[1, 2, 3, 4].map((row) => (
            <Skeleton key={row} size="h-28 w-full" />
          ))}
        </div>
      </Loading>
    </main>
  )
}
