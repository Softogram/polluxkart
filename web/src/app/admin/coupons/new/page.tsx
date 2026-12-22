import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { todayInIndia } from '@/lib/coupons'
import { AdminFrame } from '../../AdminFrame'
import { CouponForm } from '../CouponForm'

export const metadata: Metadata = {
  title: 'Add a coupon',
  description:
    'Add a coupon code that shoppers type at checkout in PolluxKart, for the people who run it.',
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
      <h1 className="text-2xl font-bold">Add a coupon</h1>
      <CouponForm today={todayInIndia()} />
      <p className="text-sm">
        <TextLink href="/admin/coupons">Back to the coupons</TextLink>
      </p>
    </AdminFrame>
  )
}
