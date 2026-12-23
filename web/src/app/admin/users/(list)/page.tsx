import { Users } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Form from 'next/form'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Field, Input, Select } from '@/components/ui/Field'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableDay } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { ROLES, STATUSES, type Account, type AccountSummary } from '../words'

export const metadata: Metadata = {
  title: 'Accounts',
  description: `The accounts of shoppers and admins of ${SHOP_NAME}, for the people who run it.`,
}

/** Every account, the newest first, to find the one of a shopper who needs help. */
export default async function AccountsPage({ searchParams }: PageProps<'/admin/users'>) {
  const filters = filtersIn(await searchParams, { text: '', role: '', status: '', page: '1' })
  let found
  try {
    found = await unwrap(
      serverApi.GET('/api/v1/admin/users', {
        params: {
          query: {
            text: filters.get('text') ?? undefined,
            role: (filters.get('role') as Account['role'] | null) ?? undefined,
            status: (filters.get('status') as Account['status'] | null) ?? undefined,
            page: Number(filters.get('page') ?? 1),
          },
        },
      }),
    )
  } catch (error) {
    return (
      <PageFailed
        error={error}
        page={filters.size === 0 ? '/admin/users' : `/admin/users?${filters}`}
      />
    )
  }

  const { items, totalItems } = found
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Accounts</h1>
      {totalItems === 0 && filters.size === 0 ? (
        <Empty
          icon={Users}
          title="No account yet"
          next={{ href: '/admin', text: 'To the admin area' }}
        >
          Shoppers show up here once they have created an account.
        </Empty>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            Find somebody by their email address or name. Open an account to see how they sign in,
            or to disable it.
          </p>
          <Filters filters={filters} />
          {items.length === 0 ? (
            <NoMatches filters={inWords(filters)} withoutFilters="/admin/users" />
          ) : (
            <>
              <p className="text-sm text-muted-foreground">
                {totalItems === 1 ? 'One account' : `${totalItems} accounts`}, the newest first
              </p>
              <ul className="divide-y divide-border rounded-lg border border-border">
                {items.map((account) => (
                  <Entry key={account.id} account={account} />
                ))}
              </ul>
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
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/users"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      <Field label="Email address or name">
        {(field) => (
          <Input
            {...field}
            type="search"
            name="text"
            maxLength={200}
            defaultValue={filters.get('text') ?? ''}
          />
        )}
      </Field>
      <Field label="Kind of account">
        {(field) => (
          <Select {...field} name="role" defaultValue={filters.get('role') ?? ''}>
            <option value="">All</option>
            {Object.entries(ROLES).map(([value, text]) => (
              <option key={value} value={value}>
                {`${text}s`}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field label="State">
        {(field) => (
          <Select {...field} name="status" defaultValue={filters.get('status') ?? ''}>
            <option value="">All</option>
            {Object.entries(STATUSES).map(([value, text]) => (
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

function Entry({ account }: { account: AccountSummary }) {
  const { id, email, name, role, status, joinedAt } = account
  return (
    <li className="space-y-1 px-4 py-3 wrap-anywhere">
      <p>
        <TextLink href={`/admin/users/${id}` as Route}>{email}</TextLink>
        {role === 'ADMIN' && (
          <>
            {' '}
            <Badge kind="secondary">Admin</Badge>
          </>
        )}
        {status === 'DISABLED' && (
          <>
            {' '}
            <Badge kind="destructive">Disabled</Badge>
          </>
        )}
      </p>
      <p className="text-sm text-muted-foreground">
        {`${name ?? 'No name given'} · Joined ${readableDay(joinedAt)}`}
      </p>
    </li>
  )
}

/** The same list with another value of one filter, or without it. */
function pageWith(filters: URLSearchParams, name: string, value?: string): Route {
  const others = [...filters].filter(([other]) => other !== name)
  const kept =
    value === undefined || (name === 'page' && value === '1') ? others : [...others, [name, value]]
  const address = new URLSearchParams(kept)
  return address.size === 0 ? '/admin/users' : `/admin/users?${address}`
}

function inWords(filters: URLSearchParams): ChosenFilter[] {
  const words: Record<string, (value: string) => string> = {
    text: (text) => text,
    role: (role) => `${ROLES[role as Account['role']] ?? role}s`,
    status: (status) => STATUSES[status as Account['status']] ?? status,
    page: (page) => `Page ${page}`,
  }
  return Object.entries(words).flatMap(([name, textOf]) => {
    const value = filters.get(name)
    return value === null ? [] : { text: textOf(value), without: pageWith(filters, name) }
  })
}
