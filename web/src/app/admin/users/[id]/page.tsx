import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { ordersOf } from '../../orders/words'
import { ROLES, waysToSignIn } from '../words'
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
      <h1 className="text-2xl font-bold wrap-anywhere">{email}</h1>
      <dl className="space-y-3">
        <Detail term="Name">{name ?? 'No name given'}</Detail>
        <Detail term="Kind of account">{ROLES[role]}</Detail>
        <Detail term="State">
          {status === 'ACTIVE' ? (
            <Badge kind="success">Active</Badge>
          ) : (
            <Badge kind="destructive">Disabled</Badge>
          )}
        </Detail>
        <Detail term="Joined">{readableMoment(joinedAt)}</Detail>
        <Detail term="Signs in with">{waysToSignIn(account)}</Detail>
        {role === 'ADMIN' && (
          <Detail term="App for codes">{authenticatorSetUp ? 'Set up' : 'Not set up yet'}</Detail>
        )}
      </dl>

      <section aria-labelledby="change" className="space-y-4 rounded-lg border border-border p-4">
        <h2 id="change" className="text-lg font-semibold">
          {role === 'ADMIN'
            ? 'Changes to an admin'
            : status === 'ACTIVE'
              ? 'If the account is misused'
              : 'This account is disabled'}
        </h2>
        {role === 'ADMIN' ? (
          <p className="text-sm">
            Admins are added and removed with a command on the shop&apos;s computer, and cannot be
            disabled here. So nobody who gets into one admin&apos;s account can shut the others out.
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
      </section>

      <p className="flex flex-wrap gap-x-6 text-sm">
        <TextLink href={ordersOf(account.id)} standsAlone>
          Orders of this account
        </TextLink>
        <TextLink
          href={`/admin/audit?${new URLSearchParams({ subject: account.id })}` as Route}
          standsAlone
        >
          Everything done to this account
        </TextLink>
        <TextLink href="/admin/users" standsAlone>
          Back to the accounts
        </TextLink>
      </p>
    </AdminFrame>
  )
}

function Detail({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div className="sm:flex sm:gap-6">
      <dt className="font-medium sm:w-40 sm:shrink-0">{term}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}
