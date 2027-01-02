import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { sellerIfAny } from '@/lib/seller'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { PageTitle } from '../../../PageTitle'
import { orderPage, type AdminOrder } from '../../words'
import { PackingSlip } from './PackingSlip'
import { PrintButton } from './PrintButton'
import { howTo, slipOf, slipPage } from './slip'

// The tab names neither the order nor anything that it cost.
export const metadata: Metadata = {
  title: 'Packing slip',
  description: `The packing slip of one order of ${SHOP_NAME}, to print and put in its box, for the people who run it.`,
}

/**
 * The packing slip of one order, to print from the browser and put in its box (#454): where it goes, and each line
 * with how many, and never what anything cost. Only the slip goes on paper. It reads the same answer as the order's
 * page, which the API gives to admins only, and it keeps nothing, so printing it twice changes nothing. An order that
 * waits for its payment, or was cancelled, has no slip. There is no loading page above it, so an order that does not
 * exist never answers with status 200 first.
 */
export default async function PackingSlipPage({
  params,
}: PageProps<'/admin/orders/[number]/packing-slip'>) {
  const { number } = await params
  let order: AdminOrder
  try {
    order = await unwrap(
      serverApi.GET('/api/v1/admin/orders/{number}', { params: { path: { number } } }),
    )
  } catch (error) {
    return <PageFailed error={error} page={slipPage(number)} />
  }
  const slip = slipOf(order)
  const replacement = 'of' in slip && slip.of === 'replacement'
  // Who sells is kept for every page, and a slip without it is still whole.
  const seller = 'of' in slip ? await sellerIfAny() : null
  const back = (
    <TextLink href={orderPage(order.number)} standsAlone>
      Back to the order
    </TextLink>
  )

  return (
    <AdminFrame>
      <div className="space-y-6 print:hidden">
        <PageTitle
          crumbs={[
            { href: '/admin/orders', text: 'Orders' },
            { href: orderPage(order.number), text: `Order ${order.number}` },
          ]}
          title={replacement ? 'Packing slip of the replacement' : 'Packing slip'}
          line={
            'of' in slip
              ? `What goes in the box of order ${order.number}, and where it goes. It shows no price.`
              : undefined
          }
        />
        {'of' in slip ? (
          <div className="space-y-4">
            <div className="flex flex-col gap-3 lg:flex-row lg:items-start lg:gap-6">
              <PrintButton />
              {back}
            </div>
            <ul className="max-w-prose list-disc space-y-1 pl-5 text-sm">
              {howTo(slip.of).map((step) => (
                <li key={step}>{step}</li>
              ))}
            </ul>
          </div>
        ) : (
          <div className="space-y-3">
            <p className="max-w-prose">{slip.none}</p>
            {back}
          </div>
        )}
      </div>
      {'of' in slip && (
        <PackingSlip order={order} of={slip.of} care={seller?.customerCare ?? null} />
      )}
    </AdminFrame>
  )
}
