import type { Metadata } from 'next'
import { CartLines } from '@/components/cart/CartLines'
import { PageFailed } from '@/components/states/PageFailed'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'

export const metadata: Metadata = {
  title: 'Your cart',
  description: `What you have chosen at ${SHOP_NAME}, at the prices of today.`,
}

/** Built for every visit with the visitor's own cookie, so it is always this browser's cart, at today's prices. */
export default async function CartPage() {
  let cart
  try {
    cart = await unwrap(serverApi.GET('/api/v1/cart'))
  } catch (error) {
    return <PageFailed error={error} page="/cart" />
  }

  return (
    <main className={`${PAGE_WIDTH} py-8`}>
      <CartLines cart={cart} />
    </main>
  )
}
