import type { Metadata } from 'next'
import { redirect } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { confirmationOf } from '@/lib/orders'
import { payPageOf } from '@/lib/payments'
import { Pay } from './Pay'

export const metadata: Metadata = {
  title: 'Pay for your order',
  description: 'Pay for your order online, in the window of our payment partner.',
}

/**
 * The page that pays one order online (#138), and the only page with Razorpay's script. Built for every visit with the
 * visitor's own cookie. The API answers only the shopper whose order it is, so another shopper and a number that no
 * order has both get "not found". An order that does not wait for its payment leads to its confirmation page.
 */
export default async function PayPage({ params }: PageProps<'/orders/[number]/pay'>) {
  const { number } = await params
  let order
  try {
    order = await unwrap(serverApi.GET('/api/v1/orders/{number}', { params: { path: { number } } }))
  } catch (error) {
    return <PageFailed error={error} page={payPageOf(number)} />
  }
  const waits =
    order.status === 'PENDING_PAYMENT' &&
    order.paymentMethod === 'ONLINE' &&
    order.paymentStatus === 'AWAITING'
  if (!waits) redirect(confirmationOf(order.number))

  return (
    <main className="mx-auto max-w-3xl px-4 py-8">
      {/* The setting was checked when the website started (src/lib/settings.ts). */}
      <Pay number={order.number} script={process.env.RAZORPAY_CHECKOUT!} />
    </main>
  )
}
