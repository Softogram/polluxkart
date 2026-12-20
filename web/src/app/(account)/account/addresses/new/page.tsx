import type { Metadata } from 'next'
import { TextLink } from '@/components/ui/TextLink'
import { AddressForm } from '../AddressForm'

export const metadata: Metadata = {
  title: 'Add an address',
  description: 'Save one more place in India where you want your orders from PolluxKart.',
}

export default function NewAddressPage() {
  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Add an address</h1>
      <AddressForm />
      <p className="text-sm">
        <TextLink href="/account/addresses">Back to your addresses</TextLink>
      </p>
    </main>
  )
}
