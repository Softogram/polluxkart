import { PackageCheck } from 'lucide-react'
import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { filtersIn } from '@/lib/filters'
import { SHOP_NAME } from '@/lib/shop'
import {
  fewerThan,
  nameOf,
  ORDERS,
  orderIn,
  sorted,
  summaryOf,
  type LowVersion,
  type Order,
} from '@/lib/low-stock'
import { AdminFrame } from '../AdminFrame'
import { LimitForm } from './LimitForm'
import { MOST_LOOKED_AT, readLowStock } from './read'

export const metadata: Metadata = {
  title: 'Low stock',
  description: `The versions that ${SHOP_NAME} runs out of soon, for the people who run it.`,
}

const ON_A_PAGE = 50

/** Every version on sale that runs low, so that admins can order more in time, and what "low" means. */
export default async function LowStockPage({ searchParams }: PageProps<'/admin/low-stock'>) {
  const filters = filtersIn(await searchParams, { sort: 'fewest', page: '1' })
  let found
  try {
    found = await readLowStock()
  } catch (error) {
    return <PageFailed error={error} page={addressOf(filters)} />
  }
  const { limit, low, looked, isCut } = found
  const order = orderIn(filters.get('sort'))
  const last = Math.max(1, Math.ceil(low.length / ON_A_PAGE))
  const page = Math.min(Math.max(1, Math.trunc(Number(filters.get('page'))) || 1), last)
  const shown = sorted(low, order).slice((page - 1) * ON_A_PAGE, page * ON_A_PAGE)

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Low stock</h1>
      <section
        aria-label="When a version runs low"
        className="space-y-4 rounded-lg border border-border p-4"
      >
        <h2 className="text-lg font-semibold">When a version runs low</h2>
        <p className="text-sm text-muted-foreground">
          {`A version is listed here when ${fewerThan(limit.units)} can still be sold: the units in the shop, without those held for orders.`}
        </p>
        <LimitForm limit={limit} />
      </section>

      {isCut && (
        <p className="rounded-md border border-warning px-4 py-3 text-sm">
          {`Only the first ${MOST_LOOKED_AT.toLocaleString('en-IN')} versions on sale were looked at, so more may run low.`}
        </p>
      )}

      {low.length === 0 ? (
        <Nothing looked={looked} limit={limit.units} />
      ) : (
        <section aria-label="Versions that run low" className="space-y-4">
          <p className="font-medium">{summaryOf(low)}</p>
          <p className="text-sm text-muted-foreground">
            Open a version to receive new units, or to see its history.
          </p>
          <nav aria-label="Order" className="flex flex-wrap items-center gap-x-6 text-sm">
            {Object.entries(ORDERS).map(([value, text]) =>
              value === order ? (
                <span key={value} aria-current="page" className="font-semibold">
                  {text}
                </span>
              ) : (
                <TextLink key={value} href={addressOf(filters, value as Order)} standsAlone>
                  {text}
                </TextLink>
              ),
            )}
          </nav>
          <Versions versions={shown} order={order} />
          <Pages page={page} last={last} addressOf={(other) => addressOf(filters, order, other)} />
        </section>
      )}
    </AdminFrame>
  )
}

function Nothing({ looked, limit }: { looked: number; limit: number }) {
  const next = { href: '/admin/products', text: 'To the products' } as const
  if (looked === 0) {
    return (
      <Empty icon={PackageCheck} title="Nothing is on sale yet" next={next}>
        So nothing can run low. Versions show up here once their product is on sale.
      </Empty>
    )
  }
  const often = limit === 0 ? '' : limit === 1 ? ' more than once' : ` more than ${limit} times`
  return (
    <Empty icon={PackageCheck} title="Nothing runs low" next={next}>
      {`Every version on sale can still be sold${often}.`}
    </Empty>
  )
}

function Versions({ versions, order }: { versions: LowVersion[]; order: Order }) {
  return (
    <table className="w-full text-sm">
      <caption className="sr-only">{`Versions that run low, ${ORDERS[order].toLowerCase()}`}</caption>
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          <Heading>Version</Heading>
          <Heading isCount>Can be sold</Heading>
        </tr>
      </thead>
      <tbody className="divide-y divide-border">
        {versions.map((version) => (
          <tr key={version.sku}>
            <td className="py-3 pr-4 align-top wrap-anywhere">
              <TextLink
                href={`/admin/products/${version.product}/versions/${version.sku}/stock` as Route}
              >
                {nameOf(version)}
              </TextLink>
              <p className="mt-1 text-muted-foreground">
                {`Code ${version.code} · ${inTheShop(version)}`}
              </p>
            </td>
            <td className="py-3 text-right align-top whitespace-nowrap">
              <p className="text-lg font-semibold tabular-nums">{version.available}</p>
              {version.available === 0 ? (
                <Badge kind="destructive">Out of stock</Badge>
              ) : (
                <Badge kind="warning">Low</Badge>
              )}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Heading({ isCount, children }: { isCount?: boolean; children: ReactNode }) {
  return (
    <th scope="col" className={`py-2 font-medium ${isCount ? 'text-right' : 'pr-4'}`}>
      {children}
    </th>
  )
}

/** Such as "10 in the shop" or "5 in the shop, 2 held for orders". */
function inTheShop({ onHand, reserved }: LowVersion): string {
  return reserved === 0
    ? `${onHand} in the shop`
    : `${onHand} in the shop, ${reserved} held for orders`
}

/** The same list in another order, or at another page. A new order begins at the first page. */
function addressOf(filters: URLSearchParams, order?: Order, page?: number): Route {
  const address = new URLSearchParams()
  const sort = order ?? orderIn(filters.get('sort'))
  if (sort !== 'fewest') address.set('sort', sort)
  const at = page ?? (order === undefined ? Number(filters.get('page') ?? 1) : 1)
  if (at > 1) address.set('page', String(at))
  return address.size === 0 ? '/admin/low-stock' : `/admin/low-stock?${address}`
}
