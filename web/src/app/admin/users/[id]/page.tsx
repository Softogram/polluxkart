import { History, ShoppingBag } from 'lucide-react'
import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box, Columns, Way } from '../../Look'
import { PageTitle } from '../../PageTitle'
import { ordersOf } from '../../orders/words'
import { ROLES, STATUSES, waysToSignIn, type Account } from '../words'
import { StatusButton } from './StatusButton'

export const metadata: Metadata = {
  title: 'An account',
  description: `One account of a shopper or an admin of ${SHOP_NAME}, for the people who run it.`,
}

/** What an admin needs to help a shopper, and the one change that they may make: disabling it. */
export default async function AccountPage({ params }: PageProps<'/admin/users/[id]'>) {
  const { id } = await params
  let account
  try {
    account = await unwrap(serverApi.GET('/api/v1/admin/users/{id}', { params: { path: { id } } }))
  } catch (error) {
    return <PageFailed error={error} page={`/admin/users/${id}`} />
  }
  const { email, name, role, status, joinedAt, authenticatorSetUp } = account

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/users', text: 'Accounts' }]}
        title={name ?? email}
        beside={
          <Badge kind={status === 'ACTIVE' ? 'success' : 'destructive'}>{STATUSES[status]}</Badge>
        }
        line={name ? email : undefined}
      />
      <Columns
        side={
          <Box title={changeTitle(account)}>
            {role === 'ADMIN' ? (
              <p className="text-sm">
                Admins are added and removed with a command on the shop&apos;s computer, and cannot
                be disabled here. So nobody who gets into one admin&apos;s account can shut the
                others out.
              </p>
            ) : (
              <>
                <p className="text-sm">
                  {status === 'ACTIVE'
                    ? 'Nobody can sign in with a disabled account. Whoever uses it is signed out everywhere at once. Nothing else changes, and an admin can enable it again.'
                    : 'Nobody can sign in with this account. Once it is enabled, its owner signs in again with their password or with Google.'}
                </p>
                <StatusButton account={{ id: account.id, email, status }} />
              </>
            )}
          </Box>
        }
      >
        <Box title="How they sign in">
          <dl className="space-y-2 text-sm">
            <Detail term="Email address">{email}</Detail>
            <Detail term="Name">{name ?? 'No name given'}</Detail>
            <Detail term="Signs in with">{waysToSignIn(account)}</Detail>
            <Detail term="Kind of account">{ROLES[role]}</Detail>
            <Detail term="Joined">{readableMoment(joinedAt)}</Detail>
            {role === 'ADMIN' && (
              <Detail term="App for codes">
                {authenticatorSetUp ? 'Set up' : 'Not set up yet'}
              </Detail>
            )}
          </dl>
        </Box>
        <Box title="What they did">
          <div className="grid gap-3 sm:grid-cols-2">
            <Way href={ordersOf(account.id)} icon={ShoppingBag}>
              Orders of this account
            </Way>
            <Way
              href={`/admin/audit?${new URLSearchParams({ subject: account.id })}` as Route}
              icon={History}
            >
              Everything done to this account
            </Way>
          </div>
        </Box>
      </Columns>
    </AdminFrame>
  )
}

/** The title of the box of the one change that an admin may make. */
function changeTitle({ role, status }: Pick<Account, 'role' | 'status'>): string {
  if (role === 'ADMIN') return 'Changes to an admin'
  return status === 'ACTIVE' ? 'If the account is misused' : 'This account is disabled'
}

function Detail({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div className="sm:flex sm:gap-6">
      <dt className="font-medium sm:w-36 sm:shrink-0">{term}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}
