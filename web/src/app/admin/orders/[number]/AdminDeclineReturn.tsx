'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Textarea } from '@/components/ui/Field'
import { declineReturnAsAdmin } from '@/lib/admin-return'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { AdminOrder } from '../words'

type Declinable = Pick<AdminOrder, 'number' | 'status' | 'allowedMoves' | 'history'>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>(['order_status_changed', 'illegal_transition'])

/** As many characters as the API keeps of a note, counted as the browser counts them. */
const LONGEST_NOTE = 500

/**
 * "Decline the return" (#151), while the order waits for its return and the API says that an admin may move it back
 * to DELIVERED. It asks why, in words for the shopper, who reads them in an email. The order is delivered again, and
 * nothing else changes. The page then loads the order again and says that the return is declined, also for a screen
 * reader. The server decides everything; this only asks it and tells what it said.
 */
export function AdminDeclineReturn({ order }: { order: Declinable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [why, setWhy] = useState('')
  const [missing, setMissing] = useState('')
  const [mistake, setMistake] = useState('')
  // What the page says once it went, until the order takes a step after this one: a return can be asked for again.
  const [news, setNews] = useState<{ words: string; steps: number } | null>(null)
  // One key for each dialog: a second press after an answer that never came is the same decline.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const allowed = order.status === 'RETURN_REQUESTED' && order.allowedMoves.includes('DELIVERED')

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setWhy('')
    setMissing('')
    setMistake('')
    setAsking(true)
  }

  async function confirm() {
    if (why.trim() === '') {
      setMissing('Please write why, for the shopper.')
      return
    }
    setPending(true)
    setMistake('')
    try {
      await declineReturnAsAdmin(order.number, { from: order.status, note: why }, key.current)
      setAsking(false)
      setNews({ words: 'The return is declined.', steps: order.history.length + 1 })
      router.refresh()
    } catch (error) {
      setMistake(explain(error))
      // A refusal stays a refusal, so the dialog closes. Without an answer, the same key can go again.
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
        setAsking(false)
        if (MOVED_ON.has(error.code)) router.refresh()
      }
    } finally {
      setPending(false)
    }
  }

  const said = news && order.history.length <= news.steps ? news.words : ''

  if (!allowed && !said && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button kind="outline" aria-disabled={!canPress || undefined} onClick={ask}>
          Decline the return
        </Button>
      )}
      {/* Empty until the return is declined, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {said}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Declining a return needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Decline the return of order ${order.number}?`}
        confirm="Decline the return"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <p>
            The shopper reads why in an email. The order is delivered again, and nothing else
            changes.
          </p>
          <div className="text-foreground">
            <Field
              label="Why, for the shopper"
              hint="Write it as you would say it to them."
              error={missing || undefined}
            >
              {(field) => (
                <Textarea
                  {...field}
                  value={why}
                  maxLength={LONGEST_NOTE}
                  disabled={pending}
                  onChange={(event) => {
                    setWhy(event.target.value)
                    if (event.target.value.trim() !== '') setMissing('')
                  }}
                />
              )}
            </Field>
          </div>
          {mistake && asking && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

const nothingToWatch = () => () => {}
