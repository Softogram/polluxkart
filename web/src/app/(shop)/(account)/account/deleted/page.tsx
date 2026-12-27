import type { Metadata } from 'next'
import { TextLink } from '@/components/ui/TextLink'
import { SHOP_NAME } from '@/lib/shop'

export const metadata: Metadata = {
  title: 'Your account is deleted',
  description: `What happens after you deleted your account at ${SHOP_NAME}.`,
}

/** The first page after the account is gone (#167). It asks the API nothing, because nobody is signed in. */
export default function AccountDeletedPage() {
  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Your account is deleted</h1>
      <p>
        You are signed out on every device, and your name, your email address and your saved
        addresses are gone from your account. We send you one last email that says so.
      </p>
      <p>Your orders stay with us for 8 years, with their invoices, because tax law wants them.</p>
      <p>
        You are welcome back at any time. <TextLink href="/register">A new account</TextLink> begins
        empty.
      </p>
      <p>
        <TextLink href="/">Go on to the shop</TextLink>
      </p>
    </main>
  )
}
