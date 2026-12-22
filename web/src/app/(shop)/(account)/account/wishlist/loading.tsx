import { Loading, Skeleton } from '@/components/states/States'

/** While the wishlist is on its way, boxes as large as its heading and its first products, so nothing jumps. */
export default function LoadingWishlist() {
  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <Loading what="Loading your wishlist">
        <div className="space-y-6">
          <Skeleton size="h-8 w-48" />
          {[1, 2, 3].map((wish) => (
            <Skeleton key={wish} size="h-32 w-full" />
          ))}
        </div>
      </Loading>
    </main>
  )
}
