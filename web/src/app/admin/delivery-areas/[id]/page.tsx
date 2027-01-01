import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { STATES } from '@/lib/address'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { shortOf } from '@/lib/delivery'
import type { Detail } from '@/lib/delivery-areas'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box } from '../../Look'
import { PageTitle } from '../../PageTitle'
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

  const kind = { IN_DAYS: 'success', NOT_DELIVERED: 'destructive', NOT_DECIDED: 'outline' } as const

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/delivery-areas', text: 'Delivery areas' }]}
        title={area.name}
        beside={
          <>
            <Badge kind={kind[area.rule]}>{shortOf(area)}</Badge>
            {area.cashOnDelivery && <Badge kind="secondary">Cash on Delivery</Badge>}
          </>
        }
        line={`${answersNow(area.answersFor)}${area.everywhereElse ? ' These are the pincodes that no area covers.' : ''}`}
      />
      <Answered area={area} />
      {area.everywhereElse ? (
        <RestForm key={area.version} area={area} />
      ) : (
        <AreaForm
          key={area.version}
          area={area}
          places={places}
          more={
            <Box title="If it must go">
              <p className="text-sm">You see first where its pincodes go.</p>
              <DeleteArea area={area} />
            </Box>
          }
        />
      )}
    </AdminFrame>
  )
}

const answersNow = (pincodes: number) =>
  pincodes === 1
    ? 'It answers for 1 pincode now.'
    : `It answers for ${pincodes.toLocaleString('en-IN')} pincodes now.`

/** The first pincodes that it answers for, by number, and those of its list that the shop does not know. */
function Answered({ area }: { area: Detail }) {
  const { answersFor, answered, unknownPincodes: unknown } = area
  if (answered.length === 0 && unknown.length === 0) return null
  return (
    <section aria-label="The pincodes that it answers for" className="space-y-2 text-sm">
      {answered.length > 0 && (
        <details className="rounded-md border border-border p-4">
          <summary className="min-h-11 cursor-pointer content-center font-medium">
            {answered.length < answersFor
              ? `The first ${answered.length} pincodes that it answers for`
              : 'Every pincode that it answers for'}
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
