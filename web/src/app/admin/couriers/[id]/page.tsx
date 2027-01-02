import type { Metadata, Route } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { STANDING } from '@/lib/couriers'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box, Columns, Reads } from '../../Look'
import { PageTitle } from '../../PageTitle'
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
  const { text, badge } = STANDING[courier.status]

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/couriers', text: 'Couriers' }]}
        title={courier.name}
        beside={<Badge kind={badge}>{text}</Badge>}
      />
      <Columns
        width="wide"
        side={
          <>
            <Reads title="Try it">
              <TryNumber courier={{ id: courier.id }} />
            </Reads>
            <Box title={hidden ? 'This courier is hidden' : 'When the shop stops using it'}>
              <p className="text-sm">
                {hidden
                  ? 'It is not offered for new parcels. The tracking links of parcels that it carried keep working.'
                  : 'Hide it, and it is no longer offered for new parcels. The tracking links of parcels that it carried keep working, and you can offer it again at any time. A courier is never deleted.'}
              </p>
              <OfferOrHide courier={{ id: courier.id, status: courier.status }} />
            </Box>
            <p className="text-sm">
              <TextLink
                href={`/admin/audit?${new URLSearchParams({ subject: courier.id })}` as Route}
                standsAlone
              >
                Everything done to this courier
              </TextLink>
            </p>
          </>
        }
      >
        <CourierForm courier={courier} />
      </Columns>
    </AdminFrame>
  )
}
