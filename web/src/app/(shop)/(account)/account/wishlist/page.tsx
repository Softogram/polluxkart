import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { WishList } from './WishList'

export const metadata: Metadata = {
  title: 'Your wishlist',
  description: `The products that you saved at ${SHOP_NAME} for later, at the prices of today.`,
}

/** Built for every visit with the visitor's own cookie, so it is always their own wishlist, at today's prices. */
export default async function WishlistPage() {
  let wishlist
  try {
    wishlist = await unwrap(serverApi.GET('/api/v1/wishlist'))
  } catch (error) {
    return <PageFailed error={error} page="/account/wishlist" />
  }

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <WishList wishlist={wishlist} />
    </main>
  )
}
