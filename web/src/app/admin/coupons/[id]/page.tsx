import { TicketPercent } from 'lucide-react'
import type { Metadata, Route } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { daysInWords, STANDINGS, termsInWords, todayInIndia, usedOfOrders } from '@/lib/coupons'
import { AdminFrame } from '../../AdminFrame'
import { Box, Columns, Reads } from '../../Look'
import { PageTitle } from '../../PageTitle'
import { CouponForm } from '../CouponForm'
import { PauseOrResume } from './PauseOrResume'

export const metadata: Metadata = {
  title: 'A coupon',
  description:
    'Change or pause a coupon of the shop, and see how often it was used, for the people who run it.',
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
  const { kind, text } = STANDINGS[coupon.standing]

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/coupons', text: 'Coupons' }]}
        title={coupon.code}
        beside={<Badge kind={kind}>{text}</Badge>}
        line="A change counts from the next checkout. Orders that are placed keep their discount."
      />
      <Columns
        side={
          <>
            <Reads title="The coupon in words">
              <div className="space-y-2 rounded-lg border-2 border-dashed border-border bg-background p-4 break-words text-foreground">
                <p className="flex items-center gap-2 font-heading text-lg font-bold break-all">
                  <TicketPercent aria-hidden className="size-5 shrink-0" />
                  {coupon.code}
                </p>
                <p>{termsInWords(coupon)}</p>
                <p>{`${daysInWords(coupon)}.`}</p>
              </div>
            </Reads>
            <Box title="Used so far">
              <p>
                <span className="block font-heading text-3xl font-bold">
                  {coupon.uses.toLocaleString('en-IN')}
                </span>
                <span className="block text-sm">{usedOfOrders(coupon)}</span>
              </p>
            </Box>
            <Box title={paused ? 'This coupon is paused' : 'When the shop stops it'}>
              <p className="text-sm">
                {paused
                  ? 'Checkout does not take it. Orders that used it keep their discount.'
                  : 'Pause it, and checkout no longer takes it. Orders that used it keep their discount, and you can let checkout take it again at any time. A coupon is never deleted.'}
              </p>
              <PauseOrResume coupon={{ id: coupon.id, status: coupon.status }} />
            </Box>
            <p className="text-sm">
              <TextLink
                href={`/admin/audit?${new URLSearchParams({ subject: coupon.id })}` as Route}
                standsAlone
              >
                Everything done to this coupon
              </TextLink>
            </p>
          </>
        }
      >
        <CouponForm coupon={coupon} today={todayInIndia()} />
      </Columns>
    </AdminFrame>
  )
}
