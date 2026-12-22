import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { buttonStyle } from '@/components/ui/Button'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { summaryOf } from '@/lib/delivery-areas'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { AreaList } from './AreaList'
import { CheckPincode } from './CheckPincode'

export const metadata: Metadata = {
  title: 'Delivery areas',
  description: `Where ${SHOP_NAME} delivers, in how many days, and where shoppers may pay in cash, for the people who run it.`,
}

/**
 * The delivery areas in their order. For a pincode, the first area that covers it answers, and
 * "Everywhere else" answers when none does.
 */
export default async function DeliveryAreasPage() {
  let overview
  try {
    overview = await unwrap(serverApi.GET('/api/v1/admin/inventory/delivery-areas'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/delivery-areas" />
  }
  const { items, pincodes, withoutPoint, version } = overview

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Delivery areas</h1>
      <p className="font-medium">{summaryOf(items)}</p>
      <p className="text-sm text-muted-foreground">
        A shopper types a pincode on the page of a product. The first area in this list that covers
        it answers: how many days delivery takes, and whether they may pay in cash. Everywhere else
        answers for every pincode that no area covers.
      </p>
      {pincodes === 0 && (
        <p className="rounded-md border border-warning px-4 py-3 text-sm">
          The shop knows no pincodes yet, so every shopper reads that we do not know their pincode.
          Somebody who runs the server brings in the India Post directory with the command
          import-pincodes, as the inventory service describes in docs/services/inventory/README.md.
        </p>
      )}
      {withoutPoint > 0 && (
        <p className="rounded-md border border-warning px-4 py-3 text-sm">
          {withoutPoint === 1
            ? '1 pincode of the directory has no point, so no circle covers it. Add it to an area by its pincode.'
            : `${withoutPoint.toLocaleString('en-IN')} pincodes of the directory have no point, so no circle covers them. Add them to an area by their pincodes.`}
        </p>
      )}
      <CheckPincode />
      <AreaList areas={items} version={version} />
      <Link href="/admin/delivery-areas/new" className={buttonStyle()}>
        Add an area
      </Link>
    </AdminFrame>
  )
}
