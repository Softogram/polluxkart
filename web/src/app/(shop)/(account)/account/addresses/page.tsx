import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AddressList } from './AddressList'

export const metadata: Metadata = {
  title: 'Your addresses',
  description: `Where you want your orders from ${SHOP_NAME}. Add, change or delete an address.`,
}

export default async function AddressesPage() {
  let addresses
  try {
    addresses = (await unwrap(serverApi.GET('/api/v1/me/addresses'))).items
  } catch (error) {
    return <PageFailed error={error} page="/account/addresses" />
  }

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <AddressList addresses={addresses} />
    </main>
  )
}
