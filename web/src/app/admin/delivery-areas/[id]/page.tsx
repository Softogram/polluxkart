import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { STATES } from '@/lib/address'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { shortOf } from '@/lib/delivery'
import type { Detail } from '@/lib/delivery-areas'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { DeleteArea, RestForm } from '../AreaActions'
import { AreaForm } from '../AreaForm'

export const metadata: Metadata = {
  title: 'A delivery area',
  description: `What a delivery area of ${SHOP_NAME} covers, and what its shoppers read, for the people who run it.`,
}

/** One area: the pincodes it answers for, and its form. */
export default async function AreaPage({ params }: PageProps<'/admin/delivery-areas/[id]'>) {
  const { id } = await params
  let area, places
  try {
    ;[area, { items: places }] = await Promise.all([
      unwrap(
        serverApi.GET('/api/v1/admin/inventory/delivery-areas/{id}', {
          params: { path: { id } },
        }),
      ),
      unwrap(serverApi.GET('/api/v1/admin/inventory/delivery-areas/places')),
    ])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/delivery-areas/${id}`} />
  }

  return (
    <AdminFrame>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-2xl font-bold break-words">{area.name}</h1>
        <Badge kind="outline">{shortOf(area)}</Badge>
        {area.cashOnDelivery && <Badge kind="secondary">Cash on Delivery</Badge>}
      </div>
      <Answered area={area} />
      {area.everywhereElse ? (
        <RestForm key={area.version} area={area} />
      ) : (
        <>
          <AreaForm key={area.version} area={area} places={places} />
          <DeleteArea area={area} />
        </>
      )}
      <p className="text-sm">
        <TextLink href="/admin/delivery-areas">Back to the delivery areas</TextLink>
      </p>
    </AdminFrame>
  )
}

/** The pincodes that it answers for, the first of them by number, and those that the shop does not know. */
function Answered({ area }: { area: Detail }) {
  const { answersFor, answered, unknownPincodes: unknown } = area
  return (
    <section className="space-y-2 text-sm">
      <p className="font-medium">
        {answersFor === 1
          ? 'It answers for 1 pincode.'
          : `It answers for ${answersFor.toLocaleString('en-IN')} pincodes.`}
        {area.everywhereElse && ' These are the pincodes that no area covers.'}
      </p>
      {answered.length > 0 && (
        <details className="rounded-md border border-border p-4">
          <summary className="min-h-11 cursor-pointer content-center font-medium">
            {answered.length < answersFor ? `The first ${answered.length} of them` : 'All of them'}
          </summary>
          <ul className="mt-2 grid gap-1 sm:grid-cols-2">
            {answered.map((place) => (
              <li key={place.pincode} className="break-words">
                <span className="tabular-nums">{place.pincode}</span> {place.district},{' '}
                {STATES[place.state]}
              </li>
            ))}
          </ul>
        </details>
      )}
      {unknown.length > 0 && (
        <p className="rounded-md border border-warning px-4 py-3">
          {`The directory does not have ${unknown.length === 1 ? 'this pincode of its list' : 'these pincodes of its list'}: ${unknown.join(', ')}. ${unknown.length === 1 ? 'It answers' : 'They answer'} nothing until an import brings ${unknown.length === 1 ? 'it' : 'them'}.`}
        </p>
      )}
    </section>
  )
}
