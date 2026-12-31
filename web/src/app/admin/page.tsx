import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { Suspense } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from './AdminFrame'
import {
  LinesLoading,
  OrdersPlaced,
  OrdersWaiting,
  PlacedLoading,
  ReviewsWaiting,
  StockWaiting,
} from './Dashboard'
import { readAccount, readOrderSummary } from './numbers'
import { PageTitle } from './PageTitle'

export const metadata: Metadata = {
  title: 'Admin',
  description: `Products, stock and orders of ${SHOP_NAME}, for the people who run it.`,
}

/**
 * The start of the admin area in look B (#424): what waits for an admin (#163, #161), each line leading to its list,
 * and the orders placed. The API guards everything that admins may do; this page asks who is signed in before
 * anything else, so that a shopper gets "not found" with its status, and only then lets the numbers come, each part
 * on its own.
 */
export default async function AdminPage() {
  let account
  try {
    account = await readAccount()
  } catch (error) {
    return <PageFailed error={error} page="/admin" />
  }
  if (account.role !== 'ADMIN') notFound()
  // One call for both parts that show the orders; each says by itself when it failed.
  const summary = readOrderSummary()
  summary.catch(() => {})

  return (
    <AdminFrame>
      <PageTitle
        title="Start"
        line={<span className="break-words">{`Signed in as ${account.email}`}</span>}
      />
      <section aria-labelledby="waiting" className="space-y-3">
        <h2 id="waiting" className="font-heading text-2xl font-semibold">
          What waits for you
        </h2>
        <ul className="divide-y divide-border overflow-hidden rounded-xl border border-border bg-card">
          <Suspense fallback={<LinesLoading what="Counting the orders" lines={3} />}>
            <OrdersWaiting summary={summary} />
          </Suspense>
          <Suspense fallback={<LinesLoading what="Counting the reviews" lines={1} />}>
            <ReviewsWaiting />
          </Suspense>
          <Suspense fallback={<LinesLoading what="Counting the stock" lines={1} />}>
            <StockWaiting />
          </Suspense>
        </ul>
      </section>
      <section aria-labelledby="placed" className="space-y-3">
        <h2 id="placed" className="font-heading text-2xl font-semibold">
          Orders placed
        </h2>
        <Suspense fallback={<PlacedLoading />}>
          <OrdersPlaced summary={summary} />
        </Suspense>
      </section>
    </AdminFrame>
  )
}
