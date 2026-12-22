import type { Metadata, Route } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { daysInWords, STANDINGS, termsInWords, todayInIndia, usesInWords } from '@/lib/coupons'
import { AdminFrame } from '../../AdminFrame'
import { CouponForm } from '../CouponForm'
import { PauseOrResume } from './PauseOrResume'

export const metadata: Metadata = {
  title: 'A coupon',
  description:
    'Change or pause a coupon of PolluxKart, and see how often it was used, for the people who run it.',
}

export default async function CouponPage({ params }: PageProps<'/admin/coupons/[id]'>) {
  const { id } = await params
  let coupon
  try {
    coupon = await unwrap(
      serverApi.GET('/api/v1/admin/promotions/coupons/{id}', { params: { path: { id } } }),
    )
  } catch (error) {
    return <PageFailed error={error} page={`/admin/coupons/${id}`} />
  }
  const paused = coupon.status === 'PAUSED'

  return (
    <AdminFrame>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-2xl font-bold break-all">{coupon.code}</h1>
        <Badge kind={STANDINGS[coupon.standing].kind}>{STANDINGS[coupon.standing].text}</Badge>
      </div>
      <div className="space-y-1 text-sm">
        <p>{termsInWords(coupon)}</p>
        <p>
          {daysInWords(coupon)}. {usesInWords(coupon)}.
        </p>
      </div>

      <section aria-labelledby="terms" className="space-y-4">
        <h2 id="terms" className="text-lg font-semibold">
          Change the terms
        </h2>
        <p className="text-sm text-muted-foreground">
          A change counts from the next checkout. Orders that are placed keep the discount that they
          got.
        </p>
        <CouponForm coupon={coupon} today={todayInIndia()} />
      </section>

      <section aria-labelledby="pause" className="space-y-4 rounded-lg border border-border p-4">
        <h2 id="pause" className="text-lg font-semibold">
          {paused ? 'This coupon is paused' : 'When the shop stops this coupon'}
        </h2>
        <p className="text-sm">
          {paused
            ? 'Checkout does not take it. Orders that used it keep their discount.'
            : 'Pause it, and checkout no longer takes it. Orders that used it keep their discount, and you can let checkout take it again at any time. A coupon is never deleted.'}
        </p>
        <PauseOrResume coupon={{ id: coupon.id, status: coupon.status }} />
      </section>

      <p className="flex flex-wrap gap-x-6 text-sm">
        <TextLink
          href={`/admin/audit?${new URLSearchParams({ subject: coupon.id })}` as Route}
          standsAlone
        >
          Everything done to this coupon
        </TextLink>
        <TextLink href="/admin/coupons" standsAlone>
          Back to the coupons
        </TextLink>
      </p>
    </AdminFrame>
  )
}
