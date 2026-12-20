'use client'

import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { Category } from '@/lib/category'
import { DeleteButton } from '../DeleteButton'

export function DeleteCategory({ category: { id, name } }: { category: Category }) {
  const remove = () =>
    unwrap(browserApi.DELETE('/api/v1/admin/catalog/categories/{id}', { params: { path: { id } } }))
  return (
    <DeleteButton what="category" remove={remove} list="/admin/categories">
      {name} will be gone, with all its specifications, and links to it will stop working.
    </DeleteButton>
  )
}
