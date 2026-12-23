import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { ruleInWords } from '@/lib/delivery-fee'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { FeeForm } from './FeeForm'

export const metadata: Metadata = {
  title: 'Delivery fee',
  description: `What an order at ${SHOP_NAME} pays for delivery, and from which value it is free.`,
}

/** The rule of the delivery fee for the whole shop, which only the checkout applies. */
export default async function DeliveryFeePage() {
  let rule
  try {
    rule = await unwrap(serverApi.GET('/api/v1/admin/checkout/delivery-fee'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/delivery-fee" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Delivery fee</h1>
      <section aria-label="The rule now" className="space-y-2">
        <h2 className="text-lg font-semibold">The rule now</h2>
        <p>{ruleInWords(rule)}</p>
        <p className="text-sm text-muted-foreground">
          The checkout shows the fee as a line of its own before the shopper orders. It compares the
          value with what the shopper pays for the goods, with GST and after any discount.
        </p>
      </section>
      <section
        aria-label="Change the rule"
        className="space-y-4 rounded-lg border border-border p-4"
      >
        <h2 className="text-lg font-semibold">Change the rule</h2>
        <FeeForm rule={rule} />
      </section>
    </AdminFrame>
  )
}
