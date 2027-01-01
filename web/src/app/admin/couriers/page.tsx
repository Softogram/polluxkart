import { Plus, Truck } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { buttonStyle } from '@/components/ui/Button'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { siteOf, STANDING, whatShoppersGet, type Courier } from '@/lib/couriers'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { CARDS, TABLE, TD, TH } from '../Look'
import { PageTitle } from '../PageTitle'

export const metadata: Metadata = {
  title: 'Couriers',
  description: `The couriers that carry the parcels of ${SHOP_NAME}, for the people who run it.`,
}

/**
 * Every courier in a table on a laptop and in cards on a phone (look B of #427): the offered ones first, then the
 * hidden ones, each part by name, as the API sends them.
 */
export default async function CouriersPage() {
  let couriers
  try {
    couriers = (await unwrap(serverApi.GET('/api/v1/admin/shipping/couriers'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/couriers" />
  }

  return (
    <AdminFrame>
      <PageTitle
        title="Couriers"
        line="Who carries your parcels. Each new parcel is given to one of those that are offered."
        aside={
          couriers.length > 0 && (
            <Link href="/admin/couriers/new" className={buttonStyle({ size: 'phoneWide' })}>
              <Plus aria-hidden className="size-4" />
              Add a courier
            </Link>
          )
        }
      />
      {couriers.length === 0 ? (
        <Empty
          icon={Truck}
          title="No courier yet"
          next={{ href: '/admin/couriers/new', text: 'Add a courier' }}
        >
          Add the couriers that carry the shop&apos;s parcels, each with the page where shoppers
          follow a parcel.
        </Empty>
      ) : (
        <>
          <Table couriers={couriers} />
          <Cards couriers={couriers} />
        </>
      )}
    </AdminFrame>
  )
}

function Table({ couriers }: { couriers: Courier[] }) {
  return (
    <table className={TABLE}>
      <caption className="sr-only">Couriers, the offered ones first</caption>
      <thead>
        <tr>
          {['Courier', 'For new parcels', 'What shoppers get'].map((head) => (
            <th key={head} scope="col" className={TH}>
              {head}
            </th>
          ))}
          <th scope="col" className={`${TH} text-right`}>
            Change
          </th>
        </tr>
      </thead>
      <tbody>
        {couriers.map((courier) => (
          <tr key={courier.id}>
            <td className={`${TD} font-semibold wrap-anywhere`}>{courier.name}</td>
            <td className={TD}>
              <Standing courier={courier} />
            </td>
            <td className={TD}>
              <Gets courier={courier} />
            </td>
            <td className={`${TD} text-right`}>
              <ChangeLink courier={courier} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Cards({ couriers }: { couriers: Courier[] }) {
  return (
    <ul aria-label="Couriers, the offered ones first" className={CARDS}>
      {couriers.map((courier) => (
        <li key={courier.id} className="space-y-2 p-4 text-sm">
          <p className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
            <span className="font-semibold wrap-anywhere">{courier.name}</span>
            <Standing courier={courier} />
          </p>
          <Gets courier={courier} />
          <ChangeLink courier={courier} />
        </li>
      ))}
    </ul>
  )
}

function Standing({ courier }: { courier: Courier }) {
  const { text, badge } = STANDING[courier.status]
  return <Badge kind={badge}>{text}</Badge>
}

function Gets({ courier }: { courier: Courier }) {
  const site = siteOf(courier.trackingPage)
  return (
    <div className="wrap-anywhere">
      <p>{whatShoppersGet(courier)}</p>
      {site && <p className="text-muted-foreground">{site}</p>}
    </div>
  )
}

function ChangeLink({ courier }: { courier: Courier }) {
  return (
    <Link href={`/admin/couriers/${courier.id}`} className={buttonStyle({ kind: 'outline' })}>
      Change <span className="sr-only">{courier.name}</span>
    </Link>
  )
}
