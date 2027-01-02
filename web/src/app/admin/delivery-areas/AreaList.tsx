'use client'

import { ArrowDown, ArrowUp, Check, type LucideIcon } from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'
import { useId } from 'react'
import { Badge } from '@/components/ui/Badge'
import { Button, buttonStyle } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { useListChange } from '@/components/ui/useListChange'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { shortOf } from '@/lib/delivery'
import { coversOf, type Listed } from '@/lib/delivery-areas'
import { CARDS, TABLE, TD, TD_NUMBER, TH, TH_NUMBER } from '../Look'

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

  const place = (area: Listed, at: number) => ({
    up: !area.everywhereElse && at > 0,
    down: !area.everywhereElse && at < own.length - 1,
  })

  return (
    <section aria-labelledby={title} className="space-y-3">
      <div className="space-y-1">
        <h2
          id={title}
          ref={heading}
          tabIndex={-1}
          className="font-heading text-xl font-semibold outline-none"
        >
          The first area that covers a pincode answers
        </h2>
        <p className="text-sm">Move an area up to let it answer before the others.</p>
      </div>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <table className={TABLE}>
        <caption className="sr-only">The areas, in the order in which they answer</caption>
        <thead>
          <tr>
            {['Place', 'Area', 'Shoppers read', 'Cash'].map((head) => (
              <th key={head} scope="col" className={TH}>
                {head}
              </th>
            ))}
            <th scope="col" className={TH_NUMBER}>
              Pincodes
            </th>
            <th scope="col" className={`${TH} text-right`}>
              Change
            </th>
          </tr>
        </thead>
        <tbody>
          {areas.map((area, at) => {
            const { up, down } = place(area, at)
            return (
              <tr key={area.id}>
                <td className={`${TD} whitespace-nowrap`}>
                  <div className="flex items-center gap-1">
                    <span className="w-6 font-medium tabular-nums">{at + 1}</span>
                    {area.everywhereElse ? (
                      <span className="text-muted-foreground">Always last</span>
                    ) : (
                      <>
                        <Arrow
                          shown={up}
                          label={`Move up ${area.name}`}
                          icon={ArrowUp}
                          disabled={pending}
                          onClick={() => move(area, -1)}
                        />
                        <Arrow
                          shown={down}
                          label={`Move down ${area.name}`}
                          icon={ArrowDown}
                          disabled={pending}
                          onClick={() => move(area, 1)}
                        />
                      </>
                    )}
                  </div>
                </td>
                <td className={`${TD} break-words`}>
                  <span className="block font-semibold">{area.name}</span>
                  <span className="block text-muted-foreground">{coversIn(area)}</span>
                </td>
                <td className={TD}>
                  <RuleBadge area={area} />
                </td>
                <td className={`${TD} whitespace-nowrap`}>
                  <Cash area={area} />
                </td>
                <td className={TD_NUMBER}>
                  <span className="block font-semibold">
                    {area.answersFor.toLocaleString('en-IN')}
                  </span>
                  {area.coveredAbove > 0 && (
                    <span className="block text-muted-foreground">{aboveOf(area)}</span>
                  )}
                </td>
                <td className={`${TD} text-right`}>
                  <ChangeLink area={area} />
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
      <ol aria-label="The areas, in the order in which they answer" className={CARDS}>
        {areas.map((area, at) => {
          const { up, down } = place(area, at)
          const which = <span className="sr-only">{area.name}</span>
          return (
            <li key={area.id} className="space-y-2 p-4 text-sm break-words">
              <p className="flex flex-wrap items-center gap-2">
                <span className="font-semibold tabular-nums">{`${at + 1}.`}</span>
                <span className="font-semibold">{area.name}</span>
                <RuleBadge area={area} />
              </p>
              <p>
                {coversIn(area)}
                {area.everywhereElse && (
                  <span className="text-muted-foreground"> Always last.</span>
                )}
              </p>
              <p>
                {`${answersFor(area.answersFor)}${area.coveredAbove > 0 ? ` ${aboveOf(area)}.` : ''} `}
                {area.cashOnDelivery ? 'Cash on Delivery.' : 'No Cash on Delivery.'}
              </p>
              <div className="flex flex-wrap gap-2">
                {up && (
                  <Button kind="outline" disabled={pending} onClick={() => move(area, -1)}>
                    Move up {which}
                  </Button>
                )}
                {down && (
                  <Button kind="outline" disabled={pending} onClick={() => move(area, 1)}>
                    Move down {which}
                  </Button>
                )}
                <ChangeLink area={area} />
              </div>
            </li>
          )
        })}
      </ol>
      <p role="status" className="text-sm empty:hidden">
        {news}
      </p>
    </section>
  )
}

/** An arrow that moves an area, or the room of one, so that the arrows of every row stand one below the other. */
function Arrow({
  shown,
  label,
  icon: Icon,
  disabled,
  onClick,
}: {
  shown: boolean
  label: string
  icon: LucideIcon
  disabled: boolean
  onClick: () => void
}) {
  if (!shown) return <span aria-hidden className="size-11" />
  return (
    <Button kind="ghost" size="icon" aria-label={label} disabled={disabled} onClick={onClick}>
      <Icon aria-hidden />
    </Button>
  )
}

function Cash({ area }: { area: Listed }) {
  if (!area.cashOnDelivery) return <>No</>
  return (
    <span className="inline-flex items-center gap-1.5">
      <Check aria-hidden className="size-4" />
      Yes
    </span>
  )
}

function ChangeLink({ area }: { area: Listed }) {
  return (
    <Link
      href={`/admin/delivery-areas/${area.id}` as Route}
      className={buttonStyle({ kind: 'outline' })}
    >
      Change <span className="sr-only">{area.name}</span>
    </Link>
  )
}

const coversIn = (area: Listed) =>
  area.everywhereElse ? 'What no area above covers' : coversOf(area.covers)

/** Such as "24 more answer above": pincodes that it covers, for which an area higher in the list answers. */
const aboveOf = ({ coveredAbove }: Listed) =>
  `${coveredAbove.toLocaleString('en-IN')} more ${coveredAbove === 1 ? 'answers' : 'answer'} above`

const answersFor = (pincodes: number) =>
  pincodes === 1
    ? 'Answers for 1 pincode.'
    : `Answers for ${pincodes.toLocaleString('en-IN')} pincodes.`

/** The word says what the colour means. */
function RuleBadge({ area }: { area: Listed }) {
  const kind = { IN_DAYS: 'success', NOT_DELIVERED: 'destructive', NOT_DECIDED: 'outline' } as const
  return <Badge kind={kind[area.rule]}>{shortOf(area)}</Badge>
}
