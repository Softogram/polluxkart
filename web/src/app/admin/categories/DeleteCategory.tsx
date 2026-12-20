'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { Category } from '@/lib/category'

export function DeleteCategory({ category: { id, name } }: { category: Category }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [mistake, setMistake] = useState('')
  const [pending, startTransition] = useTransition()

  const confirmed = () => {
    setAsking(false)
    startTransition(async () => {
      try {
        await unwrap(
          browserApi.DELETE('/api/v1/admin/catalog/categories/{id}', { params: { path: { id } } }),
        )
        router.push('/admin/categories')
      } catch (error) {
        setMistake(explain(error))
      }
    })
  }

  return (
    <div className="space-y-4">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <Button kind="outline" pending={pending} onClick={() => setAsking(true)}>
        Delete the category
      </Button>
      <ConfirmDialog
        open={asking}
        title="Delete this category?"
        confirm="Delete the category"
        onConfirm={confirmed}
        onClose={() => setAsking(false)}
      >
        {name} will be gone, with all its specifications, and links to it will stop working.
      </ConfirmDialog>
    </div>
  )
}
