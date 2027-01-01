'use client'

import type { Route } from 'next'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { SpecField } from '@/lib/category'
import { DeleteButton } from '../DeleteButton'

/** On the page of the specification. The API refuses while a product has a value of it. */
export function DeleteSpecField({ category, field }: { category: string; field: SpecField }) {
  const remove = () =>
    unwrap(
      browserApi.DELETE('/api/v1/admin/catalog/categories/{id}/fields/{field}', {
        params: { path: { id: category, field: field.id } },
      }),
    )
  return (
    <DeleteButton
      what="specification"
      remove={remove}
      list={`/admin/categories/${category}` as Route}
    >
      {`Shoppers will no longer see ${field.label} on any product of this category.`}
    </DeleteButton>
  )
}
