import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { NameForm } from './NameForm'
import { SignOutButton } from './SignOutButton'

export const metadata: Metadata = {
  title: 'My account',
  description: 'Your orders, addresses and invoices at PolluxKart, in one place.',
}

export default async function AccountPage() {
  let account
  try {
    account = await unwrap(serverApi.GET('/api/v1/me'))
  } catch (error) {
    return <PageFailed error={error} page="/account" />
  }

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">My account</h1>
      <p>
        You are signed in as <strong className="break-words">{account.email}</strong>.
      </p>
      <NameForm name={account.name ?? null} />
      <ul className="space-y-2">
        <li>
          <TextLink href="/account/addresses">Your addresses</TextLink>
        </li>
        <li>
          <TextLink href="/account/security">Your password and your devices</TextLink>
        </li>
      </ul>
      <SignOutButton />
    </main>
  )
}
