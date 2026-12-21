import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { STATES } from '@/lib/address'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { byName, shortOf, slugOf, summaryOf, type Zone } from '@/lib/delivery'
import { AdminFrame } from '../AdminFrame'

export const metadata: Metadata = {
  title: 'Delivery areas',
  description: 'How many days delivery takes in each state, for the people who run PolluxKart.',
}

/** What shoppers read in each of the 36 states and union territories when they check their pincode. */
export default async function DeliveryAreasPage() {
  let zones
  try {
    zones = (await unwrap(serverApi.GET('/api/v1/admin/inventory/delivery-zones'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/delivery-areas" />
  }
  const pincodes = zones.reduce((sum, zone) => sum + zone.pincodes, 0)

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Delivery areas</h1>
      <p className="font-medium">{summaryOf(zones)}</p>
      <p className="text-sm text-muted-foreground">
        A shopper types a pincode on the page of a product. The shop finds its state, and shows what
        you said about that state. Open a state to change it.
      </p>
      {pincodes === 0 && (
        <p className="rounded-md border border-warning px-4 py-3 text-sm">
          The shop knows no pincodes yet, so every shopper reads that we do not know their pincode.
          Somebody who runs the server brings in the India Post directory with the command
          import-pincodes, as the inventory service describes in docs/services/inventory/README.md.
        </p>
      )}
      <Zones zones={byName(zones)} />
    </AdminFrame>
  )
}

function Zones({ zones }: { zones: Zone[] }) {
  return (
    <table className="w-full text-sm">
      <caption className="sr-only">
        The states and union territories, in the order of their names
      </caption>
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          <Heading>State or union territory</Heading>
          <Heading isCount>Pincodes</Heading>
          <Heading isLast>Shoppers read</Heading>
        </tr>
      </thead>
      <tbody className="divide-y divide-border">
        {zones.map((zone) => (
          <tr key={zone.state}>
            <td className="py-3 pr-4 align-top wrap-anywhere">
              <TextLink href={`/admin/delivery-areas/${slugOf(zone.state)}` as Route}>
                {STATES[zone.state]}
              </TextLink>
            </td>
            <td className="py-3 pr-4 text-right align-top tabular-nums">
              {zone.pincodes.toLocaleString('en-IN')}
            </td>
            <td className="py-3 align-top whitespace-nowrap">
              <RuleBadge zone={zone} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** The word says what the colour means. */
function RuleBadge({ zone }: { zone: Zone }) {
  const kind = { IN_DAYS: 'success', NOT_DELIVERED: 'destructive', NOT_DECIDED: 'outline' } as const
  return <Badge kind={kind[zone.rule]}>{shortOf(zone)}</Badge>
}

function Heading({
  isCount,
  isLast,
  children,
}: {
  isCount?: boolean
  isLast?: boolean
  children: ReactNode
}) {
  return (
    <th
      scope="col"
      className={`py-2 font-medium ${isCount ? 'pr-4 text-right' : ''} ${isLast ? '' : 'pr-4'}`}
    >
      {children}
    </th>
  )
}
