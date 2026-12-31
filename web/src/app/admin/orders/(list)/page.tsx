import { ShoppingBag, SlidersHorizontal } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Form from 'next/form'
import Link from 'next/link'
import { Suspense, type ReactNode } from 'react'
import { LinePicture, StatusBadge } from '@/components/orders/OrderParts'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { SidePanel } from '@/components/store/SidePanel'
import { Button } from '@/components/ui/Button'
import { Field, Input, Select } from '@/components/ui/Field'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { formatPaise } from '@/lib/format'
import { itemsIn } from '@/lib/items'
import { moreLinesOf, STATUSES, type OrderStatus, type PaymentStatus } from '@/lib/orders'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { summaryIfAny } from '../../counts'
import { Pill, withCount } from '../../MenuCounts'
import { PACKED } from '../../numbers'
import { PageTitle } from '../../PageTitle'
import {
  inWords,
  KNOWN,
  orderPage,
  pageWith,
  PAYMENTS,
  paymentInWords,
  SORTS,
  TO_PACK,
  WAYS,
  type AdminListedOrder,
  type PaymentMethod,
  type Sort,
} from '../words'

export const metadata: Metadata = {
  title: 'Orders',
  description: `Every order of ${SHOP_NAME}, for the people who pack and send them.`,
}

/**
 * Every order of the shop, the newest first unless asked otherwise (#147). The list names no person: whoever
 * packs an order opens it, and whoever helps a shopper comes from their account, with the shopper's id in the
 * address.
 */
export default async function OrdersPage({ searchParams }: PageProps<'/admin/orders'>) {
  const filters = filtersIn(await searchParams, KNOWN)
  const shopper = filters.get('shopper')
  let found
  let owner: string | null = null
  try {
    const [list, names] = await Promise.all([
      unwrap(
        serverApi.GET('/api/v1/admin/orders', {
          params: {
            query: {
              number: filters.get('number') ?? undefined,
              status: (filters.get('status') as OrderStatus | null) ?? undefined,
              paymentMethod: (filters.get('paymentMethod') as PaymentMethod | null) ?? undefined,
              paymentStatus: (filters.get('paymentStatus') as PaymentStatus | null) ?? undefined,
              shopper: shopper ?? undefined,
              from: filters.get('from') ?? undefined,
              to: filters.get('to') ?? undefined,
              sort: (filters.get('sort') as Sort | null) ?? undefined,
              page: Number(filters.get('page') ?? 1),
            },
          },
        }),
      ),
      shopper === null
        ? null
        : unwrap(
            serverApi.GET('/api/v1/admin/users/names', { params: { query: { id: [shopper] } } }),
          ),
    ])
    found = list
    // An account that was deleted is not in the names.
    owner = names?.items.find(({ id }) => id === shopper)?.name ?? null
  } catch (error) {
    return (
      <PageFailed
        error={error}
        page={filters.size === 0 ? '/admin/orders' : `/admin/orders?${filters}`}
      />
    )
  }

  const { items, totalItems } = found
  const sort = (filters.get('sort') as Sort | null) ?? 'NEWEST'
  return (
    <AdminFrame>
      <PageTitle title="Orders" line="Open an order to see whom it goes to and what to pack." />
      {totalItems === 0 && filters.size === 0 ? (
        <Empty
          icon={ShoppingBag}
          title="No order yet"
          next={{ href: '/admin', text: 'To the start of admin' }}
        >
          Orders show up here once shoppers place them.
        </Empty>
      ) : (
        <>
          <Tabs filters={filters}>
            <Suspense fallback={<Tab {...TO_PACK_TAB} filters={filters} />}>
              <ToPackTab filters={filters} />
            </Suspense>
          </Tabs>
          {shopper !== null && (
            <p className="flex flex-wrap items-baseline gap-x-4">
              <span className="font-medium wrap-anywhere">
                {`The orders of ${owner ?? 'an account that was deleted'}`}
              </span>
              <TextLink href={pageWith(filters, 'shopper')} standsAlone>
                Show every order
              </TextLink>
            </p>
          )}
          <Filters filters={filters} />
          {items.length === 0 ? (
            <NoMatches filters={inWords(filters, owner)} withoutFilters="/admin/orders" />
          ) : (
            <>
              <p className="text-sm text-muted-foreground">
                {`${totalItems === 1 ? 'One order' : `${totalItems.toLocaleString('en-IN')} orders`}, ${SORTS[sort].toLowerCase()}. An order is confirmed once it is paid, or at once when it is paid in cash.`}
              </p>
              <Table orders={items} sort={sort} />
              <Cards orders={items} sort={sort} />
              <Pages
                page={found.page}
                last={found.totalPages}
                addressOf={(page) => pageWith(filters, 'page', String(page))}
              />
            </>
          )}
        </>
      )}
    </AdminFrame>
  )
}

/**
 * The lists that admins open most, each one status (#424): the orders to pack as the start page counts them, and the
 * others that wait for somebody, the oldest first. Every other status stays a field of the search.
 */
const TO_PACK_TAB = { text: 'To pack', href: TO_PACK }
const TABS: { text: string; href: Route }[] = [
  { text: 'All', href: '/admin/orders' },
  TO_PACK_TAB,
  { text: 'Packed', href: PACKED },
  { text: 'Shipped', href: '/admin/orders?sort=OLDEST&status=SHIPPED' },
  { text: 'Waiting for payment', href: '/admin/orders?sort=OLDEST&status=PENDING_PAYMENT' },
  { text: 'Returns', href: '/admin/orders?sort=OLDEST&status=RETURN_REQUESTED' },
]

/** A tab is the list shown when the address asks for its list and nothing else, on any of its pages. */
function isShown(href: Route, filters: URLSearchParams) {
  const asked = new URLSearchParams(filters)
  asked.delete('page')
  return new URL(href, 'http://admin').searchParams.toString() === asked.toString()
}

/** The tabs, with the number of the orders to pack, which comes on its own and is given as the children. */
/** The tabs, with "To pack" given as children: it comes on its own, with its number. */
function Tabs({ filters, children }: { filters: URLSearchParams; children: ReactNode }) {
  return (
    <nav
      aria-label="Orders by where they stand"
      className="-mx-4 overflow-x-auto px-4 sm:mx-0 sm:px-0"
    >
      <ul className="flex gap-2 whitespace-nowrap">
        {TABS.map((tab) => (
          <li key={tab.href}>
            {tab === TO_PACK_TAB ? children : <Tab {...tab} filters={filters} />}
          </li>
        ))}
      </ul>
    </nav>
  )
}

/** One tab, with the number that waits there in a pill, which its name says too, as "To pack, 3 waiting". */
function Tab(props: { text: string; href: Route; filters: URLSearchParams; count?: number }) {
  const { text, href, filters, count = 0 } = props
  const shown = isShown(href, filters)
  return (
    <Link
      href={href}
      aria-label={withCount(text, count, 'waiting')}
      aria-current={shown ? 'page' : undefined}
      className={`inline-flex min-h-11 items-center gap-2 rounded-full border px-4 text-sm ${shown ? 'border-secondary-foreground bg-secondary font-semibold text-secondary-foreground' : 'border-border font-medium text-foreground hover:bg-muted'}`}
    >
      {text}
      <Pill count={count} />
    </Link>
  )
}

/** "To pack" with the number of the orders to pack, as the menu shows it, or none when the API does not say. */
async function ToPackTab({ filters }: { filters: URLSearchParams }) {
  const summary = await summaryIfAny()
  return <Tab {...TO_PACK_TAB} filters={filters} count={summary?.toPack.orders ?? 0} />
}

/**
 * The search: the order number always, and the other filters beside it on a laptop, behind "Filters" on a phone.
 * Nothing changes before the form is sent, also without JavaScript.
 */
function Filters({ filters }: { filters: URLSearchParams }) {
  const shopper = filters.get('shopper')
  const chosen = ['status', 'paymentMethod', 'paymentStatus', 'from', 'to', 'sort'].filter((name) =>
    filters.has(name),
  ).length
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/orders"
      role="search"
      className="space-y-4"
    >
      {shopper !== null && <input type="hidden" name="shopper" value={shopper} />}
      <div className="flex flex-wrap items-end gap-3">
        <div className="min-w-40 grow basis-48 lg:max-w-sm">
          <Field label="Order number">
            {(field) => (
              <Input
                {...field}
                type="search"
                name="number"
                maxLength={20}
                autoComplete="off"
                defaultValue={filters.get('number') ?? ''}
              />
            )}
          </Field>
        </div>
        <div className="lg:hidden">
          <Button type="submit" kind="outline">
            Search
          </Button>
        </div>
        <SidePanel
          title="Filters"
          button={
            <>
              <SlidersHorizontal aria-hidden />
              {chosen === 0 ? 'Filters' : `Filters (${chosen})`}
            </>
          }
          kind="outline"
          side="right"
          width="wide"
          staysOnLaptop
          titleOnPhoneOnly
        >
          <div className="grid items-end gap-4 lg:grid-cols-4">
            <Choice
              label="Status"
              name="status"
              filters={filters}
              options={Object.entries(STATUSES).map(([value, { word }]) => [value, word])}
            />
            <Choice
              label="Way to pay"
              name="paymentMethod"
              filters={filters}
              options={Object.entries(WAYS)}
            />
            <Choice
              label="Payment"
              name="paymentStatus"
              filters={filters}
              options={Object.entries(PAYMENTS)}
            />
            <Field label="From">
              {(field) => (
                <Input
                  {...field}
                  type="date"
                  name="from"
                  defaultValue={filters.get('from') ?? ''}
                />
              )}
            </Field>
            <Field label="Until">
              {(field) => (
                <Input {...field} type="date" name="to" defaultValue={filters.get('to') ?? ''} />
              )}
            </Field>
            <Field label="Order">
              {(field) => (
                <Select {...field} name="sort" defaultValue={filters.get('sort') ?? 'NEWEST'}>
                  {Object.entries(SORTS).map(([value, text]) => (
                    <option key={value} value={value}>
                      {text}
                    </option>
                  ))}
                </Select>
              )}
            </Field>
            <div className="hidden lg:block">
              <Button type="submit" kind="outline">
                Search
              </Button>
            </div>
            <div className="pt-2 lg:hidden">
              <Button type="submit" size="wide">
                Show the orders
              </Button>
            </div>
          </div>
        </SidePanel>
      </div>
    </Form>
  )
}

interface ChoiceProps {
  label: string
  name: string
  filters: URLSearchParams
  options: [string, string][]
}

function Choice({ label, name, filters, options }: ChoiceProps) {
  return (
    <Field label={label}>
      {(field) => (
        <Select {...field} name={name} defaultValue={filters.get(name) ?? ''}>
          <option value="">All</option>
          {options.map(([value, text]) => (
            <option key={value} value={value}>
              {text}
            </option>
          ))}
        </Select>
      )}
    </Field>
  )
}

/** On a laptop: one row for each order, with what tells them apart. */
function Table({ orders, sort }: { orders: AdminListedOrder[]; sort: Sort }) {
  return (
    <table className="hidden w-full text-sm lg:table">
      <caption className="sr-only">{`Orders, ${SORTS[sort].toLowerCase()}`}</caption>
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          {['Order', 'Placed', 'What', 'Payment', 'Where it stands'].map((head) => (
            <th key={head} scope="col" className="py-2 pr-4 font-semibold">
              {head}
            </th>
          ))}
          <th scope="col" className="py-2 text-right font-semibold">
            Total
          </th>
        </tr>
      </thead>
      <tbody className="divide-y divide-border">
        {orders.map((order) => (
          <Row key={order.number} order={order} />
        ))}
      </tbody>
    </table>
  )
}

function Row({ order }: { order: AdminListedOrder }) {
  return (
    <tr>
      <td className="py-3 pr-4 align-top whitespace-nowrap">
        <TextLink href={orderPage(order.number)} standsAlone>
          {order.number}
        </TextLink>
      </td>
      <td className="py-3 pr-4 align-top">{readableMoment(order.placedAt)}</td>
      <td className="py-3 pr-4 align-top">
        <div className="flex items-start gap-3">
          <LinePicture line={{ picture: order.first.picture ?? null }} size="small" />
          <What order={order} />
        </div>
      </td>
      <td className="py-3 pr-4 align-top">{paymentInWords(order)}</td>
      <td className="py-3 pr-4 align-top">
        <StatusBadge status={order.status} />
      </td>
      <td className="py-3 text-right align-top whitespace-nowrap">
        <p className="font-semibold tabular-nums">{formatPaise(order.totalPaise)}</p>
        <p className="text-muted-foreground">{itemsIn(order.units)}</p>
      </td>
    </tr>
  )
}

/** On a phone: a card for each order, which leads to it as a whole. */
function Cards({ orders, sort }: { orders: AdminListedOrder[]; sort: Sort }) {
  return (
    <ul aria-label={`Orders, ${SORTS[sort].toLowerCase()}`} className="space-y-3 lg:hidden">
      {orders.map((order) => (
        <li
          key={order.number}
          className="relative flex gap-3 rounded-xl border border-border bg-card p-4 text-sm"
        >
          <LinePicture line={{ picture: order.first.picture ?? null }} size="medium" />
          <div className="min-w-0 grow space-y-1">
            <p className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
              {/* In a span, so that the link stays a part of the text: the whole card is what a thumb hits. */}
              <span>
                <Link
                  href={orderPage(order.number)}
                  className="font-semibold text-foreground underline decoration-primary-dark underline-offset-4 before:absolute before:inset-0"
                >
                  {order.number}
                </Link>
              </span>
              <StatusBadge status={order.status} />
            </p>
            <What order={order} />
            <p className="flex flex-wrap items-baseline justify-between gap-x-3">
              <span>{paymentInWords(order)}</span>
              <span className="font-semibold whitespace-nowrap tabular-nums">
                {formatPaise(order.totalPaise)}
              </span>
            </p>
            <p className="text-muted-foreground">
              {`${readableMoment(order.placedAt)} · ${itemsIn(order.units)}`}
            </p>
          </div>
        </li>
      ))}
    </ul>
  )
}

/** What the order holds: the first line, and how many more. */
function What({ order }: { order: AdminListedOrder }) {
  const { first } = order
  const more = moreLinesOf(order.lines)
  return (
    <p className="wrap-anywhere">
      {first.brand} {first.name}
      {first.choices && <span className="text-muted-foreground">, {first.choices}</span>}
      {more && <span className="text-muted-foreground"> {more}</span>}
    </p>
  )
}
