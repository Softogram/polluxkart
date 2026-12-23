import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { CourierForm } from '../CourierForm'

export const metadata: Metadata = {
  title: 'Add a courier',
  description: `Add a courier to ${SHOP_NAME}, for the people who run it.`,
}

export default async function NewCourierPage() {
  try {
    // The form needs nothing, but nobody except an admin may see it.
    await unwrap(serverApi.GET('/api/v1/admin/shipping/couriers'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/couriers/new" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Add a courier</h1>
      <CourierForm />
      <p className="text-sm">
        <TextLink href="/admin/couriers">Back to the couriers</TextLink>
      </p>
    </AdminFrame>
  )
}
