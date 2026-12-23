import { Truck } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'

export const metadata: Metadata = {
  title: 'Couriers',
  description: `The couriers that carry the parcels of ${SHOP_NAME}, for the people who run it.`,
}

/** The offered couriers first, then the hidden ones, each part by name, as the API sends them. */
export default async function CouriersPage() {
  let couriers
  try {
    couriers = (await unwrap(serverApi.GET('/api/v1/admin/shipping/couriers'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/couriers" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Couriers</h1>
      {couriers.length === 0 ? (
        <Empty
          icon={Truck}
          title="No courier yet"
          next={{ href: '/admin/couriers/new', text: 'Add a courier' }}
        >
          Add the couriers that carry the shop&apos;s parcels, each with the page where shoppers
          follow a parcel.
        </Empty>
      ) : (
        <>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {couriers.map(({ id, name, status, trackingPage }) => (
              <li
                key={id}
                className="flex flex-wrap items-center gap-x-3 gap-y-1 px-4 py-3 break-words"
              >
                <TextLink href={`/admin/couriers/${id}`} standsAlone>
                  {name}
                </TextLink>
                {status === 'HIDDEN' && <Badge kind="outline">Hidden</Badge>}
                {trackingPage == null && (
                  <span className="text-sm text-muted-foreground">No tracking page</span>
                )}
              </li>
            ))}
          </ul>
          <Link href="/admin/couriers/new" className={buttonStyle()}>
            Add a courier
          </Link>
        </>
      )}
    </AdminFrame>
  )
}
