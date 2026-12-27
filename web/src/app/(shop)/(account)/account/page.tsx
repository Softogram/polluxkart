import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { TermsAndPrivacy } from '@/components/TermsAndPrivacy'
import { readableDay } from '@/lib/dates'
import { SHOP_NAME } from '@/lib/shop'
import { DataExportButton } from './DataExportButton'
import { MarketingChoice } from './MarketingChoice'
import { NameForm } from './NameForm'
import { SignOutButton } from './SignOutButton'

export const metadata: Metadata = {
  title: 'My account',
  description: `Your orders, addresses and invoices at ${SHOP_NAME}, in one place.`,
}

export default async function AccountPage() {
  let account, consents
  try {
    ;[account, consents] = await Promise.all([
      unwrap(serverApi.GET('/api/v1/me')),
      unwrap(serverApi.GET('/api/v1/me/consents')),
    ])
  } catch (error) {
    return <PageFailed error={error} page="/account" />
  }
  const { terms, marketingEmails } = consents

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">My account</h1>
      <p>
        You are signed in as <strong className="break-words">{account.email}</strong>.
      </p>
      <NameForm name={account.name ?? null} />
      <ul className="space-y-2">
        <li>
          <TextLink href="/account/orders">Your orders</TextLink>
        </li>
        <li>
          <TextLink href="/account/addresses">Your addresses</TextLink>
        </li>
        <li>
          <TextLink href="/account/wishlist">Your wishlist</TextLink>
        </li>
        <li>
          <TextLink href="/account/security">Your password and your devices</TextLink>
        </li>
      </ul>
      <section aria-labelledby="your-choices" className="space-y-3">
        <h2 id="your-choices" className="text-lg font-semibold">
          Your choices
        </h2>
        <MarketingChoice
          given={marketingEmails.given}
          since={marketingEmails.since == null ? null : readableDay(marketingEmails.since)}
        />
        {terms != null && (
          <p className="text-sm">
            You agreed to <TermsAndPrivacy /> on {readableDay(terms.acceptedAt)}.
          </p>
        )}
      </section>
      <section aria-labelledby="your-data" className="space-y-3">
        <h2 id="your-data" className="text-lg font-semibold">
          Your data
        </h2>
        <DataExportButton />
        {/* An admin's account stays, because the history of changes names it. */}
        {account.role !== 'ADMIN' && (
          <p>
            Do you want to leave? <TextLink href="/account/delete">Delete your account</TextLink>
          </p>
        )}
      </section>
      <SignOutButton />
    </main>
  )
}
