import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { todayInIndia } from '@/lib/coupons'
import { AdminFrame } from '../../AdminFrame'
import { Columns } from '../../Look'
import { PageTitle } from '../../PageTitle'
import { CouponForm } from '../CouponForm'

export const metadata: Metadata = {
  title: 'Add a coupon',
  description:
    'Add a coupon code that shoppers type at checkout in the shop, for the people who run it.',
}

export default async function NewCouponPage() {
  try {
    // The form needs nothing, but nobody except an admin may see it.
    await unwrap(serverApi.GET('/api/v1/admin/promotions/coupons'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/coupons/new" />
  }

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/coupons', text: 'Coupons' }]}
        title="Add a coupon"
        line="Checkout takes it from its first day on."
      />
      <Columns side={null}>
        <CouponForm today={todayInIndia()} />
      </Columns>
    </AdminFrame>
  )
}
