import { Loading, Skeleton } from '@/components/states/States'

/** While the cart is on its way, boxes as large as its lines and its sum, so nothing jumps. */
export default function LoadingCart() {
  return (
    <main className="mx-auto max-w-5xl px-4 py-8">
      <Loading what="Loading your cart">
        <div className="grid items-start gap-6 lg:grid-cols-3">
          <Skeleton size="h-8 w-40 lg:col-span-3" />
          <div className="space-y-3 lg:col-span-2">
            {[1, 2].map((line) => (
              <Skeleton key={line} size="h-32 w-full" />
            ))}
          </div>
          <Skeleton size="h-32 w-full" />
        </div>
      </Loading>
    </main>
  )
}
