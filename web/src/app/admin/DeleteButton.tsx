'use client'

import type { Route } from 'next'
import { useRouter } from 'next/navigation'
import { useState, useTransition, type ReactNode } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { explain } from '@/lib/api/explain'

interface Props {
  /** What is deleted, such as "brand". */
  what: string
  remove: () => Promise<unknown>
  /** The list that it was in. */
  list: Route
  /** What goes with it. */
  children: ReactNode
}

/** Deletes what a page is about, after a question. */
export function DeleteButton({ what, remove, list, children }: Props) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [mistake, setMistake] = useState('')
  const [pending, startTransition] = useTransition()

  const confirmed = () => {
    setAsking(false)
    setMistake('')
    startTransition(async () => {
      try {
        await remove()
        router.push(list)
      } catch (error) {
        setMistake(explain(error))
      }
    })
  }

  return (
    <div className="space-y-4">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <Button kind="outline" pending={pending} onClick={() => setAsking(true)}>
        Delete the {what}
      </Button>
      <ConfirmDialog
        open={asking}
        title={`Delete this ${what}?`}
        confirm={`Delete the ${what}`}
        onConfirm={confirmed}
        onClose={() => setAsking(false)}
      >
        {children}
      </ConfirmDialog>
    </div>
  )
}
