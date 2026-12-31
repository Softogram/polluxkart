'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Select, Textarea } from '@/components/ui/Field'
import { askReturnAsAdmin, type ReturnReason } from '@/lib/admin-return'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { RETURN_REASONS, type AdminOrder } from '../words'
import { MAY } from './steps'

type Returnable = Pick<AdminOrder, 'number' | 'status' | 'allowedMoves' | 'history'>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>([
  'order_status_changed',
  'illegal_transition',
  'return_window_over',
])

/** As many characters as the API keeps of a note, counted as the browser counts them. */
const LONGEST_NOTE = 500

const REASONS = Object.entries(RETURN_REASONS) as [ReturnReason, string][]

/**
 * "Record a return asked for" (#151), while the API says that an admin may move the delivered order to
 * RETURN_REQUESTED: within its return window. At launch the shopper asks the shop, by phone or email, and an admin
 * records it here. It asks why, from the owner's three reasons, with a note for the shop. The page then loads the order
 * again and says that the return is recorded, also for a screen reader. The server decides everything; this only asks
 * it and tells what it said.
 *
 * @param until the last day of the return window in words, such as "9 January 2027", as the server writes it
 */
export function AdminAskReturn({ order, until }: { order: Returnable; until: string | null }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [reason, setReason] = useState<ReturnReason | ''>('')
  const [note, setNote] = useState('')
  const [missing, setMissing] = useState('')
  const [mistake, setMistake] = useState('')
  // What the page says once it went, until the order takes a step after this one: a return can be asked for again.
  const [news, setNews] = useState<{ words: string; steps: number } | null>(null)
  // One key for each dialog: a second press after an answer that never came is the same request.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  // Only a delivered order within its window may move there, as the API says.
  const allowed = MAY.askReturn(order)

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setReason('')
    setNote('')
    setMissing('')
    setMistake('')
    setAsking(true)
  }

  async function confirm() {
    if (reason === '') {
      setMissing('Please choose why the shopper asks.')
      return
    }
    setPending(true)
    setMistake('')
    try {
      await askReturnAsAdmin(order.number, { from: order.status, reason, note }, key.current)
      setAsking(false)
      setNews({ words: 'The return is recorded as asked for.', steps: order.history.length + 1 })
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
          Record a return asked for
        </Button>
      )}
      {/* Empty until the return is recorded, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {said}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Recording a return needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Record a return of order ${order.number}?`}
        confirm="Record the return"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <div className="space-y-2">
            {until && <p>{`A return may be asked for until ${until}.`}</p>}
            <p>
              The shopper gets an email that we arrange how it comes back, at no cost to them. The
              order then waits for its return until an admin accepts or declines it.
            </p>
          </div>
          <div className="space-y-4 text-foreground">
            <Field
              label="Why"
              hint="The shopper is told this in the email."
              error={missing || undefined}
            >
              {(field) => (
                <Select
                  {...field}
                  value={reason}
                  disabled={pending}
                  onChange={(event) => {
                    setReason(event.target.value as ReturnReason | '')
                    // Chosen now, so it is no longer missing.
                    setMissing('')
                  }}
                >
                  <option value="">Choose why</option>
                  {REASONS.map(([value, words]) => (
                    <option key={value} value={value}>
                      {words}
                    </option>
                  ))}
                </Select>
              )}
            </Field>
            <Field label="Note for the shop" hint="What the shopper said. They never see it.">
              {(field) => (
                <Textarea
                  {...field}
                  value={note}
                  maxLength={LONGEST_NOTE}
                  disabled={pending}
                  onChange={(event) => setNote(event.target.value)}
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
