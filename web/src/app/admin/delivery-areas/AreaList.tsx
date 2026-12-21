'use client'

import { useId } from 'react'
import type { Route } from 'next'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { useListChange } from '@/components/ui/useListChange'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { shortOf } from '@/lib/delivery'
import { coversOf, type Listed } from '@/lib/delivery-areas'

interface Props {
  /** In their order, "Everywhere else" last. */
  areas: Listed[]
  /** Of the order, which a move sends back. */
  version: number
}

/**
 * The areas in the order in which they answer. A move saves at once, with the version of the order that
 * the page showed, so that it never undoes what another admin did a moment before.
 */
export function AreaList({ areas, version }: Props) {
  const { change, heading, mistake, news, pending } = useListChange()
  const title = useId()
  const own = areas.filter((area) => !area.everywhereElse)

  const move = (area: Listed, by: -1 | 1) => {
    const order = own.map((one) => one.id).filter((id) => id !== area.id)
    order.splice(own.indexOf(area) + by, 0, area.id)
    change(
      () =>
        unwrap(
          browserApi.PUT('/api/v1/admin/inventory/delivery-areas/order', {
            params: { query: { version } },
            body: { areas: order },
          }),
        ),
      `${area.name} is one place ${by < 0 ? 'higher' : 'lower'} now.`,
    )
  }

  return (
    <section aria-labelledby={title} className="space-y-4">
      <h2 id={title} ref={heading} tabIndex={-1} className="text-xl font-semibold outline-none">
        The areas, in the order in which they answer
      </h2>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <ol className="divide-y divide-border rounded-lg border border-border">
        {areas.map((area, at) => {
          const which = <span className="sr-only">{area.name}</span>
          return (
            <li key={area.id} className="space-y-3 p-4">
              <div className="space-y-1 text-sm break-words">
                <p className="flex flex-wrap items-center gap-2">
                  <span className="font-medium tabular-nums">{at + 1}.</span>
                  <TextLink standsAlone href={`/admin/delivery-areas/${area.id}` as Route}>
                    {area.name}
                  </TextLink>
                  <RuleBadge area={area} />
                  {area.cashOnDelivery && <Badge kind="secondary">Cash on Delivery</Badge>}
                  {area.everywhereElse && <Badge kind="outline">Always last</Badge>}
                </p>
                <p>
                  {area.everywhereElse
                    ? 'Every pincode that no area above covers.'
                    : `Covers ${coversOf(area.covers)}.`}
                </p>
                <p className="text-muted-foreground">
                  {answersFor(area.answersFor)}
                  {area.coveredAbove > 0 &&
                    ` ${area.coveredAbove.toLocaleString('en-IN')} more that it covers ${area.coveredAbove === 1 ? 'answers' : 'answer'} to areas higher in the list.`}
                </p>
              </div>
              {!area.everywhereElse && own.length > 1 && (
                <div className="flex flex-wrap gap-2">
                  {at > 0 && (
                    <Button kind="outline" disabled={pending} onClick={() => move(area, -1)}>
                      Move up {which}
                    </Button>
                  )}
                  {at < own.length - 1 && (
                    <Button kind="outline" disabled={pending} onClick={() => move(area, 1)}>
                      Move down {which}
                    </Button>
                  )}
                </div>
              )}
            </li>
          )
        })}
      </ol>
      <p role="status" className="text-sm">
        {news}
      </p>
    </section>
  )
}

const answersFor = (pincodes: number) =>
  pincodes === 1
    ? 'Answers for 1 pincode.'
    : `Answers for ${pincodes.toLocaleString('en-IN')} pincodes.`

/** The word says what the colour means. */
function RuleBadge({ area }: { area: Listed }) {
  const kind = { IN_DAYS: 'success', NOT_DELIVERED: 'destructive', NOT_DECIDED: 'outline' } as const
  return <Badge kind={kind[area.rule]}>{shortOf(area)}</Badge>
}
