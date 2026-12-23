import type { Metadata, Route } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { CourierForm } from '../CourierForm'
import { OfferOrHide } from './OfferOrHide'
import { TryNumber } from './TryNumber'

export const metadata: Metadata = {
  title: 'A courier',
  description: `Change, try or hide a courier of ${SHOP_NAME}, for the people who run it.`,
}

export default async function CourierPage({ params }: PageProps<'/admin/couriers/[id]'>) {
  const { id } = await params
  let courier
  try {
    courier = await unwrap(
      serverApi.GET('/api/v1/admin/shipping/couriers/{id}', { params: { path: { id } } }),
    )
  } catch (error) {
    return <PageFailed error={error} page={`/admin/couriers/${id}`} />
  }
  const hidden = courier.status === 'HIDDEN'

  return (
    <AdminFrame>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-2xl font-bold break-words">{courier.name}</h1>
        {hidden && <Badge kind="outline">Hidden</Badge>}
      </div>
      <CourierForm courier={courier} />

      <section aria-labelledby="try" className="space-y-4 rounded-lg border border-border p-4">
        <h2 id="try" className="text-lg font-semibold">
          Try a tracking number
        </h2>
        <TryNumber courier={{ id: courier.id }} />
      </section>

      <section aria-labelledby="offer" className="space-y-4 rounded-lg border border-border p-4">
        <h2 id="offer" className="text-lg font-semibold">
          {hidden ? 'This courier is hidden' : 'When the shop stops using this courier'}
        </h2>
        <p className="text-sm">
          {hidden
            ? 'It is not offered for new parcels. The tracking links of parcels that it carried keep working.'
            : 'Hide it, and it is no longer offered for new parcels. The tracking links of parcels that it carried keep working, and you can offer it again at any time. A courier is never deleted.'}
        </p>
        <OfferOrHide courier={{ id: courier.id, status: courier.status }} />
      </section>

      <p className="flex flex-wrap gap-x-6 text-sm">
        <TextLink
          href={`/admin/audit?${new URLSearchParams({ subject: courier.id })}` as Route}
          standsAlone
        >
          Everything done to this courier
        </TextLink>
        <TextLink href="/admin/couriers" standsAlone>
          Back to the couriers
        </TextLink>
      </p>
    </AdminFrame>
  )
}
