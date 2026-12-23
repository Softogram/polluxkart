import { ShoppingBag } from 'lucide-react'
import type { Metadata } from 'next'
import Form from 'next/form'
import { StatusBadge } from '@/components/orders/OrderParts'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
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
      <h1 className="text-2xl font-bold">Orders</h1>
      {totalItems === 0 && filters.size === 0 ? (
        <Empty
          icon={ShoppingBag}
          title="No order yet"
          next={{ href: '/admin', text: 'To the admin area' }}
        >
          Orders show up here once shoppers place them.
        </Empty>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            Open an order to see whom it goes to and what to pack. An order is confirmed once it is
            paid, or at once when it is paid in cash.
          </p>
          <TextLink href={TO_PACK} standsAlone>
            Waiting to be packed, the oldest first
          </TextLink>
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
                {`${totalItems === 1 ? 'One order' : `${totalItems.toLocaleString('en-IN')} orders`}, ${SORTS[sort].toLowerCase()}`}
              </p>
              <Table orders={items} sort={sort} />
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

function Filters({ filters }: { filters: URLSearchParams }) {
  const shopper = filters.get('shopper')
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/orders"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      {shopper !== null && <input type="hidden" name="shopper" value={shopper} />}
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
          <Input {...field} type="date" name="from" defaultValue={filters.get('from') ?? ''} />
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
      <Button type="submit" kind="outline">
        Search
      </Button>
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

/** Two columns, so that the list fits a phone: what the order is, and what it costs. */
function Table({ orders, sort }: { orders: AdminListedOrder[]; sort: Sort }) {
  return (
    <table className="w-full text-sm">
      <caption className="sr-only">{`Orders, ${SORTS[sort].toLowerCase()}`}</caption>
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          <th scope="col" className="py-2 pr-4 font-medium">
            Order
          </th>
          <th scope="col" className="py-2 text-right font-medium">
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
  const { first } = order
  const more = moreLinesOf(order.lines)
  return (
    <tr>
      <td className="space-y-1 py-3 pr-4 align-top wrap-anywhere">
        <p className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <TextLink href={orderPage(order.number)} standsAlone>
            {order.number}
          </TextLink>
          <StatusBadge status={order.status} />
        </p>
        <p className="text-muted-foreground">
          {`${readableMoment(order.placedAt)} · ${paymentInWords(order)}`}
        </p>
        <p>
          {first.brand} {first.name}
          {first.choices && <span className="text-muted-foreground">, {first.choices}</span>}
          {more && <span className="text-muted-foreground"> {more}</span>}
        </p>
      </td>
      <td className="py-3 text-right align-top whitespace-nowrap">
        <p className="font-semibold tabular-nums">{formatPaise(order.totalPaise)}</p>
        <p className="text-muted-foreground">{itemsIn(order.units)}</p>
      </td>
    </tr>
  )
}
