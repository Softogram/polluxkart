import { PackageOpen, SearchX } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { notFound } from 'next/navigation'
import { LinePicture, StatusBadge } from '@/components/orders/OrderParts'
import { Message } from '@/components/states/Message'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { buttonStyle } from '@/components/ui/Button'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { filtersIn } from '@/lib/filters'
import { formatPaise } from '@/lib/format'
import { itemsIn } from '@/lib/items'
import { dayOf, moreLinesOf, orderPageOf, ordersPage, type ListedOrder } from '@/lib/orders'

export const metadata: Metadata = {
  title: 'Your orders',
  description: 'Every order that you placed, the newest first, with where each one stands now.',
}

/**
 * The shopper's own orders, ten on a page, the newest first (#136). Built for every visit with the visitor's own
 * cookie: the API lists only the orders of the session, so there is no address of anybody else's list.
 */
export default async function OrdersPage({ searchParams }: PageProps<'/account/orders'>) {
  const asked = filtersIn(await searchParams, { page: '1' }).get('page') ?? '1'
  // No list has a page "abc". A number that the API does not take, such as 0, is "not found" from its answer.
  if (!/^\d{1,9}$/.test(asked)) notFound()
  const page = Number(asked)
  let found
  try {
    found = await unwrap(serverApi.GET('/api/v1/orders', { params: { query: { page } } }))
  } catch (error) {
    return <PageFailed error={error} page={ordersPage(page)} />
  }

  const { items, totalItems, totalPages } = found
  return (
    <main className="mx-auto max-w-3xl space-y-6 px-4 py-8">
      <h1 className="text-2xl font-bold">Your orders</h1>
      {totalItems === 0 ? (
        <Empty
          icon={PackageOpen}
          title="You have no orders yet"
          next={{ href: '/', text: 'Go shopping' }}
        >
          Your orders show here once you have placed one.
        </Empty>
      ) : items.length === 0 ? (
        <Message icon={SearchX} title={`There is no page ${found.page} of your orders`}>
          <Link href="/account/orders" className={buttonStyle()}>
            To your newest orders
          </Link>
        </Message>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            {totalItems === 1 ? 'One order' : `${totalItems} orders`}, the newest first
          </p>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {items.map((order) => (
              <Entry key={order.number} order={order} />
            ))}
          </ul>
          <Pages page={found.page} last={totalPages} addressOf={ordersPage} />
        </>
      )}
    </main>
  )
}

/** One order in the list: enough to know it again, and the way to its page. */
function Entry({ order }: { order: ListedOrder }) {
  const { first } = order
  const more = moreLinesOf(order.lines)
  return (
    <li className="flex gap-3 p-4">
      <LinePicture line={first} />
      <div className="min-w-0 grow space-y-1">
        <div className="flex flex-wrap items-center justify-between gap-x-3">
          <h2 className="font-heading text-base font-bold">
            <TextLink href={orderPageOf(order.number)} standsAlone>
              {`Order ${order.number}`}
            </TextLink>
          </h2>
          <StatusBadge status={order.status} />
        </div>
        <p className="text-sm text-muted-foreground">Placed on {dayOf(order.placedAt)}</p>
        <p className="text-sm break-words">
          {first.brand} {first.name}
          {first.choices && `, ${first.choices}`}
          {more && <span className="text-muted-foreground"> {more}</span>}
        </p>
        <p className="text-sm">
          {itemsIn(order.units)},{' '}
          <strong className="font-heading">{formatPaise(order.totalPaise)}</strong>
        </p>
      </div>
    </li>
  )
}
