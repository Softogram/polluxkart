import { Plus, TicketPercent } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { buttonStyle } from '@/components/ui/Button'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import {
  daysInWords,
  isTakenToday,
  runningInWords,
  STANDINGS,
  termsInWords,
  usedOf,
  usesInWords,
  type Coupon,
} from '@/lib/coupons'
import { AdminFrame } from '../AdminFrame'
import { CARDS, TABLE, TD, TD_NUMBER, TH, TH_NUMBER } from '../Look'
import { PageTitle } from '../PageTitle'

export const metadata: Metadata = {
  title: 'Coupons',
  description:
    'The coupon codes that shoppers type at checkout, with their uses, for the people who run it.',
}

/**
 * Every coupon in two groups (look B of #427): those that checkout takes today, and those that it does not take, each
 * the newest first, as the API sends them, with what it takes off, its days and how often it was used.
 */
export default async function CouponsPage() {
  let coupons
  try {
    coupons = (await unwrap(serverApi.GET('/api/v1/admin/promotions/coupons'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/coupons" />
  }
  const taken = coupons.filter(isTakenToday)
  const others = coupons.filter((coupon) => !isTakenToday(coupon))

  return (
    <AdminFrame>
      <PageTitle
        title="Coupons"
        line="Codes that shoppers type at checkout."
        aside={
          coupons.length > 0 && (
            <Link href="/admin/coupons/new" className={buttonStyle({ size: 'phoneWide' })}>
              <Plus aria-hidden className="size-4" />
              Add a coupon
            </Link>
          )
        }
      />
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
          <Group
            title="Checkout takes these today"
            line={runningInWords(taken.length)}
            coupons={taken}
          />
          {others.length > 0 && (
            <Group
              title="Checkout does not take these"
              line="They have not started, are paused, used up or over. Orders that used one keep their discount."
              coupons={others}
            />
          )}
        </>
      )}
    </AdminFrame>
  )
}

function Group({ title, line, coupons }: { title: string; line: string; coupons: Coupon[] }) {
  return (
    <section aria-label={title} className="space-y-3">
      <div className="space-y-1">
        <h2 className="font-heading text-xl font-semibold">{title}</h2>
        <p className="text-sm">{line}</p>
      </div>
      {coupons.length > 0 && (
        <>
          <Table title={title} coupons={coupons} />
          <Cards title={title} coupons={coupons} />
        </>
      )}
    </section>
  )
}

function Table({ title, coupons }: { title: string; coupons: Coupon[] }) {
  return (
    <table className={TABLE}>
      <caption className="sr-only">{title}</caption>
      <thead>
        <tr>
          {['Code', 'What it takes off', 'Days'].map((head) => (
            <th key={head} scope="col" className={TH}>
              {head}
            </th>
          ))}
          <th scope="col" className={TH_NUMBER}>
            Used
          </th>
          <th scope="col" className={TH}>
            State
          </th>
          <th scope="col" className={`${TH} text-right`}>
            Open
          </th>
        </tr>
      </thead>
      <tbody>
        {coupons.map((coupon) => (
          <tr key={coupon.id}>
            <td className={`${TD} font-semibold break-all`}>{coupon.code}</td>
            <td className={TD}>{termsInWords(coupon)}</td>
            <td className={TD}>{daysInWords(coupon)}</td>
            <td className={TD_NUMBER}>
              <Used coupon={coupon} />
            </td>
            <td className={TD}>
              <State coupon={coupon} />
            </td>
            <td className={`${TD} text-right`}>
              <OpenLink coupon={coupon} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Cards({ title, coupons }: { title: string; coupons: Coupon[] }) {
  return (
    <ul aria-label={title} className={CARDS}>
      {coupons.map((coupon) => (
        <li key={coupon.id} className="space-y-2 p-4 text-sm">
          <p className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
            <span className="font-semibold break-all">{coupon.code}</span>
            <State coupon={coupon} />
          </p>
          <p>{termsInWords(coupon)}</p>
          <p>{`${daysInWords(coupon)}. ${usesInWords(coupon)}.`}</p>
          <OpenLink coupon={coupon} />
        </li>
      ))}
    </ul>
  )
}

function Used({ coupon }: { coupon: Coupon }) {
  const { count, of } = usedOf(coupon)
  return (
    <>
      <span className="block font-semibold">{count}</span>
      <span className="block text-muted-foreground">{of}</span>
    </>
  )
}

function State({ coupon }: { coupon: Coupon }) {
  const { kind, text } = STANDINGS[coupon.standing]
  return <Badge kind={kind}>{text}</Badge>
}

function OpenLink({ coupon }: { coupon: Coupon }) {
  return (
    <Link href={`/admin/coupons/${coupon.id}`} className={buttonStyle({ kind: 'outline' })}>
      Open <span className="sr-only">{coupon.code}</span>
    </Link>
  )
}
