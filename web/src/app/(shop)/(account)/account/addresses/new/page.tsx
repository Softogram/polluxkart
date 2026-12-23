import type { Metadata } from 'next'
import { TextLink } from '@/components/ui/TextLink'
import { isForCheckout } from '@/lib/checkout'
import { SHOP_NAME } from '@/lib/shop'
import { AddressForm } from '../AddressForm'

export const metadata: Metadata = {
  title: 'Add an address',
  description: `Save one more place in India where you want your orders from ${SHOP_NAME}.`,
}

/** From the checkout, it leads back there with the new address. */
export default async function NewAddressPage({
  searchParams,
}: PageProps<'/account/addresses/new'>) {
  const forCheckout = isForCheckout(await searchParams)
  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Add an address</h1>
      <AddressForm forCheckout={forCheckout} />
      <p className="text-sm">
        {forCheckout ? (
          <TextLink href="/checkout">Back to the checkout</TextLink>
        ) : (
          <TextLink href="/account/addresses">Back to your addresses</TextLink>
        )}
      </p>
    </main>
  )
}
