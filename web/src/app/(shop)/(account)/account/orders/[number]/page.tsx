import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { orderPageOf } from '@/lib/orders'
import { OrderDetail } from './OrderDetail'

export const metadata: Metadata = {
  title: 'One of your orders',
  description: 'Where your order stands, what happened to it, what you ordered, and where it goes.',
}

/**
 * The order's own page (#136), which the email of an order leads to. Built for every visit with the visitor's own
 * cookie, and never kept. The API answers only the shopper whose order it is, so another shopper and a number that no
 * order has both get the page "not found". There is no loading page above it, so a missing order never answers with
 * status 200 first.
 */
export default async function OrderPage({ params }: PageProps<'/account/orders/[number]'>) {
  const { number } = await params
  let order
  try {
    order = await unwrap(serverApi.GET('/api/v1/orders/{number}', { params: { path: { number } } }))
  } catch (error) {
    return <PageFailed error={error} page={orderPageOf(number)} />
  }

  return (
    <main className="mx-auto max-w-3xl space-y-6 px-4 py-8">
      <OrderDetail order={order} />
    </main>
  )
}
