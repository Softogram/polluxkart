import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { STATES } from '@/lib/address'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { stateOf } from '@/lib/delivery'
import { AdminFrame } from '../../AdminFrame'
import { ZoneForm } from '../ZoneForm'

export const metadata: Metadata = {
  title: 'Delivery to a state',
  description:
    'Whether PolluxKart delivers to a state, and in how many days, for the people who run it.',
}

export default async function DeliveryZonePage({
  params,
}: PageProps<'/admin/delivery-areas/[state]'>) {
  const slug = (await params).state
  const state = stateOf(slug)
  if (!state) notFound()
  let zones
  try {
    zones = (await unwrap(serverApi.GET('/api/v1/admin/inventory/delivery-zones'))).items
  } catch (error) {
    return <PageFailed error={error} page={`/admin/delivery-areas/${slug}`} />
  }
  const zone = zones.find((known) => known.state === state)
  if (!zone) notFound()
  const name = STATES[state]

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{name}</h1>
      <p className="text-sm text-muted-foreground">
        {zone.pincodes === 0
          ? `The shop knows no pincode in ${name} yet.`
          : `The shop knows ${zone.pincodes === 1 ? 'one pincode' : `${zone.pincodes.toLocaleString('en-IN')} pincodes`} in ${name}. What you choose here holds for all of them.`}
      </p>
      <ZoneForm zone={zone} />
      <p className="text-sm">
        <TextLink href="/admin/delivery-areas">Back to the delivery areas</TextLink>
      </p>
    </AdminFrame>
  )
}
