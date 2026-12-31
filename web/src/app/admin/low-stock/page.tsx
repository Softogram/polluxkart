import { PackageCheck } from 'lucide-react'
import type { Metadata, Route } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import Link from 'next/link'
import { Pages } from '@/components/ui/Pages'
import { buttonStyle } from '@/components/ui/Button'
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
import { CARDS, TABLE, TD, TD_NUMBER, TH, TH_NUMBER, Tabs, Thumb } from '../Look'
import { PageTitle } from '../PageTitle'
import { LimitForm } from './LimitForm'
import { MOST_LOOKED_AT, readLowStock } from './read'

export const metadata: Metadata = {
  title: 'Low stock',
  description: `The versions that ${SHOP_NAME} runs out of soon, for the people who run it.`,
}

const ON_A_PAGE = 50

/**
 * Every version on sale that runs low, so that admins can order more in time, with what "low" means and the way
 * to the units that arrived.
 */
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
      <PageTitle
        title="Low stock"
        line={
          low.length > 0
            ? summaryOf(low)
            : 'Versions on sale that run out soon stand here, so that you can order more in time.'
        }
      />
      <section
        aria-label="When a version runs low"
        className="space-y-3 rounded-xl bg-secondary p-5 text-sm text-secondary-foreground"
      >
        <p>
          A version stands here when <strong>{fewerThan(limit.units)}</strong> can still be sold:
          the units in the shop, without those held for orders.
        </p>
        {/* No space-y here: it puts room under the summary also while the form is shut. */}
        <details className="group">
          <summary className="inline-flex min-h-11 cursor-pointer items-center font-medium underline underline-offset-4 group-open:mb-4">
            Change this number
          </summary>
          {/* On white, because the field's hint is quiet grey, too faint on sage. */}
          <div className="rounded-lg bg-card p-4 text-card-foreground">
            <LimitForm limit={limit} />
          </div>
        </details>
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
          <Tabs
            label="Order"
            tabs={(Object.keys(ORDERS) as Order[]).map((one) => ({
              text: ORDERS[one],
              href: addressOf(filters, one),
              isShown: one === order,
            }))}
          />
          <Table versions={shown} order={order} />
          <Cards versions={shown} order={order} />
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

const stockOf = ({ product, sku }: LowVersion) =>
  `/admin/products/${product}/versions/${sku}/stock` as Route

/** The word with the number, never colour alone. */
function Left({ available }: { available: number }) {
  return available === 0 ? (
    <Badge kind="destructive">Out of stock</Badge>
  ) : (
    <Badge kind="warning">Low</Badge>
  )
}

/** To the page of the version's stock, where the units that arrived are added. */
function UnitsArrived({ version }: { version: LowVersion }) {
  return (
    <Link href={stockOf(version)} className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}>
      Units arrived<span className="sr-only">{`: ${nameOf(version)}`}</span>
    </Link>
  )
}

/** On a laptop: a row for each version, with its three numbers. */
function Table({ versions, order }: { versions: LowVersion[]; order: Order }) {
  return (
    <table className={TABLE}>
      <caption className="sr-only">{`Versions that run low, ${ORDERS[order].toLowerCase()}`}</caption>
      <thead>
        <tr>
          <th scope="col" className={TH}>
            Version
          </th>
          <th scope="col" className={TH_NUMBER}>
            In the shop
          </th>
          <th scope="col" className={TH_NUMBER}>
            Held for orders
          </th>
          <th scope="col" className={TH_NUMBER}>
            Can be sold
          </th>
          <th scope="col" className={TH}>
            Do
          </th>
        </tr>
      </thead>
      <tbody>
        {versions.map((version) => (
          <tr key={version.sku}>
            <td className={TD}>
              <div className="flex items-center gap-3">
                <Thumb picture={version.picture} size="row" />
                <div className="min-w-0 wrap-anywhere">
                  <TextLink href={stockOf(version)} standsAlone>
                    {nameOf(version)}
                  </TextLink>
                  <p className="text-muted-foreground">{`Code ${version.code}`}</p>
                </div>
              </div>
            </td>
            <td className={TD_NUMBER}>{version.onHand}</td>
            <td className={TD_NUMBER}>{version.reserved}</td>
            <td className={TD_NUMBER}>
              <span className="inline-flex items-center gap-2">
                <Left available={version.available} />
                <span className="text-lg font-semibold">{version.available}</span>
              </span>
            </td>
            <td className={TD}>
              <UnitsArrived version={version} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** On a phone: a card for each version, its number large beside its name. */
function Cards({ versions, order }: { versions: LowVersion[]; order: Order }) {
  return (
    <ul aria-label={`Versions that run low, ${ORDERS[order].toLowerCase()}`} className={CARDS}>
      {versions.map((version) => (
        <li key={version.sku} className="space-y-3 p-4 text-sm">
          <div className="flex items-start gap-3">
            <Thumb picture={version.picture} size="card" />
            <div className="min-w-0 flex-1 space-y-1 wrap-anywhere">
              <p className="font-semibold">{nameOf(version)}</p>
              <p className="text-muted-foreground">{`Code ${version.code} · ${inTheShop(version)}`}</p>
              <Left available={version.available} />
            </div>
            <p className="text-right">
              <span className="block font-heading text-2xl font-bold tabular-nums">
                {version.available}
              </span>
              <span className="text-muted-foreground">can be sold</span>
            </p>
          </div>
          <UnitsArrived version={version} />
        </li>
      ))}
    </ul>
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
