import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { AddressForm } from '../AddressForm'

export const metadata: Metadata = {
  title: 'Change an address',
  description:
    'Correct one of your addresses at PolluxKart. Orders that you placed stay as they are.',
}

export default async function ChangeAddressPage({ params }: PageProps<'/account/addresses/[id]'>) {
  const { id } = await params
  let addresses
  try {
    addresses = (await unwrap(serverApi.GET('/api/v1/me/addresses'))).items
  } catch (error) {
    return <PageFailed error={error} page={`/account/addresses/${id}`} />
  }
  const address = addresses.find((saved) => saved.id === id)
  if (!address) notFound()

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Change an address</h1>
      <AddressForm address={address} />
      <p className="text-sm">
        <TextLink href="/account/addresses">Back to your addresses</TextLink>
      </p>
    </main>
  )
}
