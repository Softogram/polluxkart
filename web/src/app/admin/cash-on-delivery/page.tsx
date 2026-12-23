import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { ruleInWords } from '@/lib/cash-on-delivery'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { CashForm } from './CashForm'

export const metadata: Metadata = {
  title: 'Cash on Delivery',
  description: `How much one order may cost in cash at ${SHOP_NAME}, how many a shopper may have at once, and its fee.`,
}

/** The rule of cash on delivery for the whole shop, which the checkout and placing an order apply. */
export default async function CashOnDeliveryPage() {
  let rule
  try {
    rule = await unwrap(serverApi.GET('/api/v1/admin/checkout/cash-on-delivery'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/cash-on-delivery" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Cash on Delivery</h1>
      <section aria-label="The rule now" className="space-y-2">
        <h2 className="text-lg font-semibold">The rule now</h2>
        <p>{ruleInWords(rule)}</p>
        <p className="text-sm text-muted-foreground">
          The highest total counts every fee, because the courier collects all of it. The checkout
          says why when an order cannot be paid in cash, and placing an order checks the rule again.
        </p>
        <p className="text-sm text-muted-foreground">
          Whether cash is offered at all is set area by area, on the page of{' '}
          <TextLink href="/admin/delivery-areas">delivery areas</TextLink>.
        </p>
      </section>
      <section
        aria-label="Change the rule"
        className="space-y-4 rounded-lg border border-border p-4"
      >
        <h2 className="text-lg font-semibold">Change the rule</h2>
        <CashForm rule={rule} />
      </section>
    </AdminFrame>
  )
}
