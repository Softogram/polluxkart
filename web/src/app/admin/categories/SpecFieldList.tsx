'use client'

import { ListChecks } from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'
import { useState } from 'react'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button, buttonStyle } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { useListChange } from '@/components/ui/useListChange'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { aboutField, type SpecField } from '@/lib/category'

interface Props {
  /** The id of the category. */
  category: string
  fields: SpecField[]
}

/** What is known about each product of a category, in the order that shoppers see. */
export function SpecFieldList({ category, fields }: Props) {
  const { change, heading, mistake, news, pending } = useListChange()
  const [asked, setAsked] = useState<SpecField>()
  const newField = `/admin/categories/${category}/specifications/new` as Route
  const at = (field: string) => ({ params: { path: { id: category, field } } })

  const moveUp = ({ id, label }: SpecField) =>
    change(
      () =>
        unwrap(
          browserApi.POST('/api/v1/admin/catalog/categories/{id}/fields/{field}/move-up', at(id)),
        ),
      `${label} is one place higher now.`,
    )

  const confirmed = ({ id, label }: SpecField) => {
    setAsked(undefined)
    change(
      () =>
        unwrap(browserApi.DELETE('/api/v1/admin/catalog/categories/{id}/fields/{field}', at(id))),
      `${label} is deleted.`,
    )
  }

  return (
    <section className="space-y-4">
      <h2 ref={heading} tabIndex={-1} className="text-xl font-semibold outline-none">
        Specifications
      </h2>
      <p className="text-sm">
        What shoppers read about each product here, such as the size of the display.
      </p>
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
          <ul className="divide-y divide-border rounded-lg border border-border">
            {fields.map((field, index) => {
              const { id, label, group, filterable, comparable, variant } = field
              const which = <span className="sr-only">{label}</span>
              return (
                <li key={id} className="space-y-4 p-4">
                  <div className="space-y-1 text-sm break-words">
                    <p className="flex flex-wrap items-center gap-2 font-medium">
                      {label}
                      {filterable && <Badge kind="secondary">Filter</Badge>}
                      {comparable && <Badge kind="secondary">Compare</Badge>}
                      {variant && <Badge kind="secondary">Versions</Badge>}
                    </p>
                    <p>Under the heading {group}</p>
                    <p className="text-muted-foreground">{aboutField(field)}</p>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <Link
                      href={`/admin/categories/${category}/specifications/${id}`}
                      className={buttonStyle({ kind: 'outline' })}
                    >
                      Change {which}
                    </Link>
                    {index > 0 && (
                      <Button kind="outline" disabled={pending} onClick={() => moveUp(field)}>
                        Move up {which}
                      </Button>
                    )}
                    <Button kind="ghost" disabled={pending} onClick={() => setAsked(field)}>
                      Delete {which}
                    </Button>
                  </div>
                </li>
              )
            })}
          </ul>
          <Link href={newField} className={buttonStyle()}>
            Add a specification
          </Link>
        </>
      )}
      <p role="status" className="text-sm">
        {news}
      </p>
      <ConfirmDialog
        open={asked !== undefined}
        title="Delete this specification?"
        confirm="Delete the specification"
        onConfirm={() => asked && confirmed(asked)}
        onClose={() => setAsked(undefined)}
      >
        {asked && `Shoppers will no longer see ${asked.label} on any product of this category.`}
      </ConfirmDialog>
    </section>
  )
}
