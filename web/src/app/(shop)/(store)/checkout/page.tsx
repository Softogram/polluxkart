import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { chosenIn } from '@/lib/checkout'
import { Checkout } from './Checkout'

export const metadata: Metadata = {
  title: 'Checkout',
  description:
    'Where your order goes, how you pay, and what it costs with delivery and GST, before you order.',
}

/**
 * Built for every visit with the visitor's own cookie. The server reads the address book, which only a signed-in
 * shopper has, and the browser asks for the cart and the quote (#131).
 */
export default async function CheckoutPage({ searchParams }: PageProps<'/checkout'>) {
  let addresses
  try {
    addresses = (await unwrap(serverApi.GET('/api/v1/me/addresses'))).items
  } catch (error) {
    return <PageFailed error={error} page="/checkout" />
  }
  const chosen = chosenIn(await searchParams, addresses)

  return (
    <main className={`${PAGE_WIDTH} space-y-6 py-8`}>
      <h1 className="text-2xl font-bold">Checkout</h1>
      <Checkout addresses={addresses} chosen={chosen} />
    </main>
  )
}
