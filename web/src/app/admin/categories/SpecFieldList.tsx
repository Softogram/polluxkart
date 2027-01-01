'use client'

import { ArrowUp, Check, ListChecks, Plus } from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'
import { Fragment } from 'react'
import { Empty } from '@/components/states/States'
import { Button, buttonStyle } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { useListChange } from '@/components/ui/useListChange'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { aboutField, type SpecField } from '@/lib/category'
import { CARDS, TABLE, TD, TH } from '../Look'

interface Props {
  /** The id of the category. */
  category: string
  fields: SpecField[]
}

/** What shoppers can do with a specification, in the words of its column. */
const CAN = [
  ['filterable', 'Filter'],
  ['comparable', 'Compare'],
  ['variant', 'Choose a version'],
] as const

/**
 * What is known about each product of a category, in the order that shoppers see, under its heading. A heading
 * stands where the heading changes, so one that stands twice says that its specifications are apart.
 */
export function SpecFieldList({ category, fields }: Props) {
  const { change, heading, mistake, news, pending } = useListChange()
  const newField = `/admin/categories/${category}/specifications/new` as Route
  const pageOf = (id: string) => `/admin/categories/${category}/specifications/${id}` as Route

  const moveUp = ({ id, label }: SpecField) =>
    change(
      () =>
        unwrap(
          browserApi.POST('/api/v1/admin/catalog/categories/{id}/fields/{field}/move-up', {
            params: { path: { id: category, field: id } },
          }),
        ),
      `${label} is one place higher now.`,
    )
  const headed = fields.map((field, at) => ({
    field,
    at,
    startsGroup: at === 0 || fields[at - 1]!.group !== field.group,
  }))

  return (
    <section aria-labelledby="specifications" className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-1">
          <h2
            id="specifications"
            ref={heading}
            tabIndex={-1}
            className="font-heading text-xl font-semibold outline-none"
          >
            Specifications
          </h2>
          <p className="text-sm text-muted-foreground">
            What shoppers read about each product here, such as the size of the display.
          </p>
        </div>
        {fields.length > 0 && (
          <Link href={newField} className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}>
            <Plus aria-hidden />
            Add a specification
          </Link>
        )}
      </div>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {fields.length === 0 ? (
        <Empty
          icon={ListChecks}
          title="No specification yet"
          next={{ href: newField, text: 'Add a specification' }}
        >
          Add what shoppers compare before they buy.
        </Empty>
      ) : (
        <>
          <table className={TABLE}>
            <caption className="sr-only">Specifications, in the order that shoppers see</caption>
            <thead>
              <tr>
                {['Specification', 'What you fill in', 'Shoppers can', 'Change'].map((head) => (
                  <th key={head} scope="col" className={TH}>
                    {head}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {headed.map(({ field, at, startsGroup }) => (
                <Fragment key={field.id}>
                  {startsGroup && (
                    <tr>
                      <th
                        scope="colgroup"
                        colSpan={4}
                        className="border-b border-border bg-secondary px-3 py-2 text-left font-semibold text-secondary-foreground"
                      >
                        {field.group}
                      </th>
                    </tr>
                  )}
                  <tr>
                    <td className={`${TD} font-medium wrap-anywhere`}>{field.label}</td>
                    <td className={`${TD} wrap-anywhere`}>{aboutField(field)}</td>
                    <td className={TD}>
                      <Can field={field} />
                    </td>
                    <td className={TD}>
                      <Actions
                        field={field}
                        isFirst={at === 0}
                        pending={pending}
                        moveUp={moveUp}
                        page={pageOf(field.id)}
                      />
                    </td>
                  </tr>
                </Fragment>
              ))}
            </tbody>
          </table>
          <ul aria-label="Specifications, in the order that shoppers see" className={CARDS}>
            {headed.map(({ field, at }) => (
              <li key={field.id} className="space-y-2 p-4 text-sm">
                <p className="font-medium wrap-anywhere">
                  {field.label}
                  <span className="font-normal text-muted-foreground">{` · ${field.group}`}</span>
                </p>
                <p className="wrap-anywhere">{aboutField(field)}</p>
                <Can field={field} />
                <Actions
                  field={field}
                  isFirst={at === 0}
                  pending={pending}
                  moveUp={moveUp}
                  page={pageOf(field.id)}
                />
              </li>
            ))}
          </ul>
        </>
      )}
      <p role="status" className="text-sm">
        {news}
      </p>
    </section>
  )
}

/** Each with a tick, and nothing for what shoppers cannot do. */
function Can({ field }: { field: SpecField }) {
  const can = CAN.filter(([what]) => field[what])
  if (can.length === 0) return <span className="text-muted-foreground">Read it</span>
  return (
    <ul className="flex flex-wrap gap-x-4 gap-y-1">
      {can.map(([what, words]) => (
        <li key={what} className="inline-flex items-center gap-1">
          <Check aria-hidden className="size-4 text-secondary-foreground" />
          {words}
        </li>
      ))}
    </ul>
  )
}

interface ActionsProps {
  field: SpecField
  isFirst: boolean
  pending: boolean
  moveUp: (field: SpecField) => void
  page: Route
}

function Actions({ field, isFirst, pending, moveUp, page }: ActionsProps) {
  return (
    <span className="flex items-center gap-2">
      {!isFirst && (
        <Button
          kind="ghost"
          size="icon"
          disabled={pending}
          aria-label={`Move up ${field.label}`}
          onClick={() => moveUp(field)}
        >
          <ArrowUp aria-hidden />
        </Button>
      )}
      <TextLink href={page} standsAlone>
        Change <span className="sr-only">{field.label}</span>
      </TextLink>
    </span>
  )
}
