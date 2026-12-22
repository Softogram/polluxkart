import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { confirmationOf } from '@/lib/orders'
import { Confirmation } from './Confirmation'

export const metadata: Metadata = {
  title: 'Your order',
  description: 'What you ordered, what it costs, where it goes, and when it comes.',
}

/**
 * The page after "Place order", and the page that the email of an order leads to (#135). Built for every visit with
 * the visitor's own cookie, and never kept. The API answers only the shopper whose order it is, so another shopper and
 * a number that no order has both get the page "not found". There is no loading page above it, so a missing order
 * never answers with status 200 first.
 */
export default async function ConfirmationPage({
  params,
}: PageProps<'/orders/[number]/confirmation'>) {
  const { number } = await params
  let order
  try {
    order = await unwrap(serverApi.GET('/api/v1/orders/{number}', { params: { path: { number } } }))
  } catch (error) {
    return <PageFailed error={error} page={confirmationOf(number)} />
  }

  return (
    <main className="mx-auto max-w-3xl space-y-6 px-4 py-8">
      <Confirmation order={order} />
    </main>
  )
}
