import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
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
      <h1 className="text-2xl font-bold">Add a delivery area</h1>
      <AreaForm places={places} />
      <p className="text-sm">
        <TextLink href="/admin/delivery-areas">Back to the delivery areas</TextLink>
      </p>
    </AdminFrame>
  )
}
