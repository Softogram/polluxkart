import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { DeleteAccount } from './DeleteAccount'

export const metadata: Metadata = {
  title: 'Delete your account',
  description: `What goes and what stays when you delete your account at ${SHOP_NAME}.`,
}

/** What goes, what stays and why, and then the form, or the orders that stand in the way (#167). */
export default async function DeleteAccountPage() {
  let account, deletion
  try {
    ;[account, deletion] = await Promise.all([
      unwrap(serverApi.GET('/api/v1/me')),
      unwrap(serverApi.GET('/api/v1/me/deletion')),
    ])
  } catch (error) {
    return <PageFailed error={error} page="/account/delete" />
  }

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Delete your account</h1>
      {/* Somebody who comes back from Google may have chosen another person there. */}
      <p>
        This is about the account of <strong className="break-words">{account.email}</strong>. Once
        it is deleted, nobody can bring it back.
      </p>
      <DeleteAccount
        email={account.email}
        confirmWith={deletion.confirmWith}
        orders={deletion.orders}
      >
        <section aria-labelledby="what-goes" className="space-y-3">
          <h2 id="what-goes" className="text-lg font-semibold">
            What goes
          </h2>
          <ul className="list-disc space-y-2 pl-5">
            <li>Your name, your email address, and the way you sign in</li>
            <li>Your saved addresses, your cart and your wishlist</li>
            <li>Your reviews, also those that others can read</li>
            <li>Your choices about offers and news by email</li>
            <li>
              The UPI ID or bank account that you gave us to pay back the cash of a returned order
            </li>
          </ul>
          <p>Every device that is signed in to your account is signed out at once.</p>
        </section>
        <section aria-labelledby="what-stays" className="space-y-3">
          <h2 id="what-stays" className="text-lg font-semibold">
            What stays
          </h2>
          <p>
            Your orders stay for 8 years, with their invoices and with the credit notes that took an
            invoice back, because tax law wants them. They hold the name, the address and the phone
            number that you gave for the delivery.
          </p>
          <p>We also note that you asked for this and when, with a number instead of your name.</p>
        </section>
        <section aria-labelledby="do-first" className="space-y-3">
          <h2 id="do-first" className="text-lg font-semibold">
            What to do first
          </h2>
          <ul className="list-disc space-y-2 pl-5">
            <li>
              Download the invoices that you need from{' '}
              <TextLink href="/account/orders">your orders</TextLink>. Afterwards you cannot open
              your orders here any more.
            </li>
            <li>If something is wrong with an order, settle that first.</li>
            <li>
              Download a copy of your data on the page{' '}
              <TextLink href="/account">My account</TextLink>, if you want one.
            </li>
          </ul>
        </section>
      </DeleteAccount>
    </main>
  )
}
