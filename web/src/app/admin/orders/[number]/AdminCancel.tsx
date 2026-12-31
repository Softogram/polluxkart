'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Select, Textarea } from '@/components/ui/Field'
import { cancelAsAdmin, moneyAfterAdminCancel, type CancelReason } from '@/lib/admin-cancel'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { CANCEL_REASONS, type AdminOrder } from '../words'
import { MAY } from './steps'

type Cancellable = Pick<
  AdminOrder,
  'number' | 'status' | 'paymentMethod' | 'allowedMoves' | 'refundIfCancelledPaise'
>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>([
  'order_status_changed',
  'illegal_transition',
  'order_being_shipped',
])

/** As many characters as the API keeps of a note, counted as the browser counts them. */
const LONGEST_NOTE = 500

const REASONS = Object.entries(CANCEL_REASONS) as [CancelReason, string][]

/**
 * "Cancel this order" (#153), while the API says that an admin may cancel it: until it is shipped. It asks first,
 * names the money that goes back, and asks why, with a note for the shop. The page then loads the order again and
 * says that it is cancelled, also for a screen reader. The server decides everything; this only asks it and tells
 * what it said.
 */
export function AdminCancel({ order }: { order: Cancellable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [reason, setReason] = useState<CancelReason | ''>('')
  const [note, setNote] = useState('')
  const [missing, setMissing] = useState<{ reason?: string; note?: string }>({})
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came is the same cancel. A second press while
  // the first is worked on cannot happen: the dialog switches its button off until the answer comes.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const allowed = MAY.cancel(order)

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setReason('')
    setNote('')
    setMissing({})
    setMistake('')
    setAsking(true)
  }

  async function confirm() {
    const lacking = {
      reason: reason === '' ? 'Please choose why.' : undefined,
      note: note.trim() === '' ? 'Please write a note for the shop.' : undefined,
    }
    setMissing(lacking)
    if (reason === '' || lacking.note) return
    setPending(true)
    setMistake('')
    try {
      await cancelAsAdmin(order.number, { from: order.status, reason, note }, key.current)
      setAsking(false)
      setNews('The order is cancelled.')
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

  if (!allowed && !news && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button kind="outline" aria-disabled={!canPress || undefined} onClick={ask}>
          Cancel this order
        </Button>
      )}
      {/* Empty until the order is cancelled, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Cancelling needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Cancel order ${order.number}?`}
        confirm="Cancel the order"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <div className="space-y-2">
            <p>It will not be packed or sent, and a cancel cannot be undone.</p>
            <p>{moneyAfterAdminCancel(order)}</p>
          </div>
          <div className="space-y-4 text-foreground">
            <Field label="Why" hint="The shopper is told this in an email." error={missing.reason}>
              {(field) => (
                <Select
                  {...field}
                  value={reason}
                  disabled={pending}
                  onChange={(event) => {
                    setReason(event.target.value as CancelReason | '')
                    // Chosen now, so it is no longer missing.
                    setMissing((was) => ({ ...was, reason: undefined }))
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
            <Field label="Note for the shop" hint="The shopper never sees it." error={missing.note}>
              {(field) => (
                <Textarea
                  {...field}
                  value={note}
                  maxLength={LONGEST_NOTE}
                  disabled={pending}
                  onChange={(event) => {
                    setNote(event.target.value)
                    if (event.target.value.trim() !== '')
                      setMissing((was) => ({ ...was, note: undefined }))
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
