import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Columns } from '../../Look'
import { PageTitle } from '../../PageTitle'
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
      <PageTitle
        crumbs={[{ href: '/admin/couriers', text: 'Couriers' }]}
        title="Add a courier"
        line="Once it is added, you can try a tracking number on its page."
      />
      <Columns side={null}>
        <CourierForm />
      </Columns>
    </AdminFrame>
  )
}
