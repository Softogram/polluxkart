import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { Suspense } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame, AREAS } from './AdminFrame'
import {
  OrderNumbers,
  OrderNumbersLoading,
  ReviewNumbers,
  ReviewNumbersLoading,
  StockNumbers,
  StockNumbersLoading,
} from './Dashboard'

export const metadata: Metadata = {
  title: 'Admin',
  description: `Products, stock and orders of ${SHOP_NAME}, for the people who run it.`,
}

/**
 * The home of the admin area: the numbers of a normal day (#163) and the reviews that wait (#161), and every area. The API guards everything that
 * admins may do; this page asks who is signed in before anything else, so that a shopper gets "not found" with its
 * status, and only then lets the numbers come, each part on its own.
 */
export default async function AdminPage() {
  let account
  try {
    account = await unwrap(serverApi.GET('/api/v1/me'))
  } catch (error) {
    return <PageFailed error={error} page="/admin" />
  }
  if (account.role !== 'ADMIN') notFound()

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Admin</h1>
      <p>
        You are signed in as <strong className="break-words">{account.email}</strong>.
      </p>
      <div className="grid gap-4 md:grid-cols-2">
        <Suspense fallback={<OrderNumbersLoading />}>
          <OrderNumbers />
        </Suspense>
        <Suspense fallback={<StockNumbersLoading />}>
          <StockNumbers />
        </Suspense>
        <Suspense fallback={<ReviewNumbersLoading />}>
          <ReviewNumbers />
        </Suspense>
      </div>
      <section aria-labelledby="areas" className="space-y-4">
        <h2 id="areas" className="text-lg font-semibold">
          Everything in the admin area
        </h2>
        <ul className="grid gap-4 md:grid-cols-2">
          {AREAS.map(({ href, name, about }) => (
            <li key={href} className="space-y-2 rounded-lg border border-border p-4">
              <p className="font-medium">
                <TextLink href={href}>{name}</TextLink>
              </p>
              <p className="text-sm">{about}</p>
            </li>
          ))}
        </ul>
      </section>
    </AdminFrame>
  )
}
