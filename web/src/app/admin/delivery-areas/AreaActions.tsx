'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition, type SyntheticEvent } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain, type Mistakes } from '@/lib/api/explain'
import {
  draftOf,
  formOf,
  mistakesOfArea,
  moveOf,
  readsOf,
  type Detail,
  type Draft,
  type DraftField,
} from '@/lib/delivery-areas'
import { Columns, Question, Reads, Slip } from '../Look'
import { SaveRow } from '../SaveRow'
import { PromiseFields } from './PromiseFields'

const LIST = '/admin/delivery-areas'

/**
 * What "Everywhere else" promises. It covers what no area covers, so a change of it moves no pincode,
 * and it is saved at once.
 */
export function RestForm({ area }: { area: Detail }) {
  const router = useRouter()
  const [draft, setDraft] = useState<Draft>(() => draftOf(area))
  const [mistakes, setMistakes] = useState<Mistakes<DraftField>>({ fields: {}, form: null })
  const [pending, setPending] = useState(false)
  const [leaving, startLeaving] = useTransition()

  async function save(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const checked = formOf(draft, { everywhereElse: true })
    if ('mistakes' in checked) return setMistakes(checked.mistakes)
    setMistakes({ fields: {}, form: null })
    setPending(true)
    try {
      await unwrap(
        browserApi.PUT('/api/v1/admin/inventory/delivery-areas/{id}', {
          params: { path: { id: area.id }, query: { version: area.version } },
          body: checked.form,
        }),
      )
      startLeaving(() => router.push(LIST))
    } catch (error) {
      setMistakes(mistakesOfArea(error, draft))
    } finally {
      setPending(false)
    }
  }

  const reads = readsOf(draft, area.answered[0])
  return (
    <form
      aria-label="Change Everywhere else"
      method="post"
      noValidate
      onSubmit={(event) => void save(event)}
      className="space-y-5"
    >
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Columns
        side={
          <Reads title="What shoppers will read">
            <Slip>
              <p>{reads ?? 'Type the fewest and the most days, and the sentence stands here.'}</p>
            </Slip>
          </Reads>
        }
      >
        <Question number={1} title="Do we deliver to every pincode that no area covers?">
          <PromiseFields
            question="Do we deliver to every pincode that no area covers?"
            promise={draft}
            change={(changes) => setDraft((before) => ({ ...before, ...changes }))}
            mistakes={mistakes.fields}
          />
        </Question>
        <SaveRow pending={pending || leaving} news="" line="Shoppers read it at once." />
      </Columns>
    </form>
  )
}

/**
 * Deletes an area, after saying where its pincodes go: to the next area below that covers them, or to
 * Everywhere else.
 */
export function DeleteArea({ area }: { area: Detail }) {
  const router = useRouter()
  const [moves, setMoves] = useState<string[] | null>(null)
  const [mistake, setMistake] = useState('')
  const [pending, setPending] = useState(false)
  const [leaving, startLeaving] = useTransition()
  const where = {
    params: { path: { id: area.id }, query: { version: area.version } },
  }

  async function ask() {
    setMistake('')
    setPending(true)
    try {
      const preview = await unwrap(
        browserApi.POST('/api/v1/admin/inventory/delivery-areas/{id}/preview', {
          ...where,
          body: {},
        }),
      )
      setMoves(preview.moves.length > 0 ? preview.moves.map(moveOf) : ['No pincode moves.'])
    } catch (error) {
      setMistake(explain(error))
    } finally {
      setPending(false)
    }
  }

  async function remove() {
    setPending(true)
    try {
      await unwrap(browserApi.DELETE('/api/v1/admin/inventory/delivery-areas/{id}', where))
      startLeaving(() => router.push(LIST))
    } catch (error) {
      setMoves(null)
      setMistake(explain(error))
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="space-y-4">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <Button kind="outline" pending={pending && !moves} onClick={() => void ask()}>
        Delete the area
      </Button>
      <ConfirmDialog
        open={moves !== null}
        title={`Delete ${area.name}?`}
        confirm="Delete the area"
        pending={pending || leaving}
        onConfirm={() => void remove()}
        onClose={() => setMoves(null)}
      >
        <div className="space-y-2 break-words">
          {moves?.map((sentence) => (
            <p key={sentence}>{sentence}</p>
          ))}
        </div>
      </ConfirmDialog>
    </div>
  )
}
