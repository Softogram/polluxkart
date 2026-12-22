import { TicketPercent } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { daysInWords, STANDINGS, termsInWords, usesInWords } from '@/lib/coupons'
import { AdminFrame } from '../AdminFrame'

export const metadata: Metadata = {
  title: 'Coupons',
  description:
    'The coupon codes that shoppers type at checkout, with their uses, for the people who run it.',
}

/** Every coupon, the newest first, as the API sends them, with where each stands today and how often it was used. */
export default async function CouponsPage() {
  let coupons
  try {
    coupons = (await unwrap(serverApi.GET('/api/v1/admin/promotions/coupons'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/coupons" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Coupons</h1>
      {coupons.length === 0 ? (
        <Empty
          icon={TicketPercent}
          title="No coupon yet"
          next={{ href: '/admin/coupons/new', text: 'Add a coupon' }}
        >
          Add a code that shoppers type at checkout, with what it takes off, on which days and how
          often.
        </Empty>
      ) : (
        <>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {coupons.map((coupon) => (
              <li key={coupon.id} className="space-y-1 px-4 py-3 break-words">
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                  <TextLink href={`/admin/coupons/${coupon.id}`} standsAlone>
                    {coupon.code}
                  </TextLink>
                  <Badge kind={STANDINGS[coupon.standing].kind}>
                    {STANDINGS[coupon.standing].text}
                  </Badge>
                </div>
                <p className="text-sm">{termsInWords(coupon)}</p>
                <p className="text-sm text-muted-foreground">
                  {daysInWords(coupon)}. {usesInWords(coupon)}.
                </p>
              </li>
            ))}
          </ul>
          <Link href="/admin/coupons/new" className={buttonStyle()}>
            Add a coupon
          </Link>
        </>
      )}
    </AdminFrame>
  )
}
