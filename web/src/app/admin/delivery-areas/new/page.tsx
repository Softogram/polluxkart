import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'
import { AreaForm } from '../AreaForm'

export const metadata: Metadata = {
  title: 'Add a delivery area',
  description: `Add a delivery area to ${SHOP_NAME}: what it covers, its days and Cash on Delivery, for the people who run it.`,
}

export default async function NewAreaPage() {
  let places
  try {
    places = (await unwrap(serverApi.GET('/api/v1/admin/inventory/delivery-areas/places'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/delivery-areas/new" />
  }

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/delivery-areas', text: 'Delivery areas' }]}
        title="Add a delivery area"
        line="Nothing is saved before you have seen which pincodes move to it."
      />
      <AreaForm places={places} />
    </AdminFrame>
  )
}
