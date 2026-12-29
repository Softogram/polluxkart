'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input, Textarea } from '@/components/ui/Field'
import { acceptReturnAsAdmin, moneyAfterAccept, replaceReturnAsAdmin } from '@/lib/admin-return'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { RETURN_REASONS, type AdminOrder } from '../words'

type Acceptable = Pick<
  AdminOrder,
  | 'number'
  | 'status'
  | 'paymentMethod'
  | 'allowedMoves'
  | 'refundIfReturnedPaise'
  | 'lines'
  | 'returnAsked'
  | 'mayRecordCash'
>

/**
 * Refusals after which the page loads the order again, to show where it stands now: it moved, or its cash is not
 * recorded, so that "Record the cash" shows.
 */
const MOVED_ON = new Set<string>([
  'order_status_changed',
  'illegal_transition',
  'cash_not_recorded',
  'replacement_in_progress',
])

/** As many characters as the API keeps of a note, counted as the browser counts them. */
const LONGEST_NOTE = 500

/** A whole number with nothing else, spaces at its ends allowed. */
const WHOLE = /^\s*\d{1,5}\s*$/

/**
 * "Accept the return" (#401), while the order waits for its return and the API says that an admin may move it to
 * RETURNED: for an order paid online, or one in cash whose cash is recorded. It asks how many units of each line
 * passed the shop's check, each field empty so that the admin types what they found, and a note for the shop when any
 * is written off. It names the money that goes back, and that the invoice is taken back. An order in cash whose cash
 * may still be recorded gets a line that says so instead. The page then loads the order again and says that the
 * return is accepted, also for a screen reader. The server decides everything; this only asks it and tells what it
 * said.
 *
 * With {@code replacement}, the same dialog is "Send a replacement" (#403), while the API says that an admin may move
 * the order to REPLACEMENT_DUE: the shopper chose the same item again at no charge. It asks the same, and says that
 * one more of each line is held in stock now, that nothing goes back and that the invoice stays. The line about the
 * cash stands once, beside "Accept the return".
 */
export function AdminAcceptReturn({
  order,
  replacement = false,
}: {
  order: Acceptable
  replacement?: boolean
}) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [units, setUnits] = useState<string[]>([])
  const [note, setNote] = useState('')
  const [missing, setMissing] = useState<{ units: (string | undefined)[]; note?: string }>({
    units: [],
  })
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came is the same acceptance. A second press
  // while the first is worked on cannot happen: the dialog switches its button off until the answer comes.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const waiting = order.status === 'RETURN_REQUESTED'
  const allowed =
    waiting && order.allowedMoves.includes(replacement ? 'REPLACEMENT_DUE' : 'RETURNED')
  // The API offers neither for an order in cash until its cash is recorded (AdminReturns.mayAccept).
  const cashFirst = !replacement && waiting && !allowed && order.mayRecordCash
  const action = replacement ? 'Send a replacement' : 'Accept the return'

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setUnits(order.lines.map(() => ''))
    setNote('')
    setMissing({ units: [] })
    setMistake('')
    setAsking(true)
  }

  /** What is wrong with the number typed for a line, if anything. */
  function wrongIn(typed: string, quantity: number): string | undefined {
    if (WHOLE.test(typed) && Number(typed) <= quantity) return undefined
    return `Give a number from 0 to ${quantity}.`
  }

  async function confirm() {
    const wrongUnits = order.lines.map(({ quantity }, line) => wrongIn(units[line] ?? '', quantity))
    const back = units.map(Number)
    const writesOff = order.lines.some(({ quantity }, line) => (back[line] ?? 0) < quantity)
    const lacking = {
      units: wrongUnits,
      note: writesOff && note.trim() === '' ? 'Please write why units are written off.' : undefined,
    }
    setMissing(lacking)
    if (wrongUnits.some(Boolean) || lacking.note) return
    setPending(true)
    setMistake('')
    try {
      const asked = { from: order.status, unitsBack: back, note: note.trim() === '' ? null : note }
      await (replacement ? replaceReturnAsAdmin : acceptReturnAsAdmin)(
        order.number,
        asked,
        key.current,
      )
      setAsking(false)
      setNews(
        replacement ? 'The return is accepted with a replacement.' : 'The return is accepted.',
      )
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

  // A returned order never moves on (RETURNED is an end), and a replaced one only once it is shipped (#435), so the
  // news can stand as long as the page.
  if (!allowed && !cashFirst && !news && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {cashFirst && (
        <p className="text-sm">
          A return of an order paid in cash is accepted once its cash is recorded.
        </p>
      )}
      {allowed && (
        <Button
          kind={replacement ? 'outline' : undefined}
          aria-disabled={!canPress || undefined}
          onClick={ask}
        >
          {action}
        </Button>
      )}
      {/* Empty until the return is accepted, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          {replacement
            ? 'Sending a replacement needs JavaScript.'
            : 'Accepting a return needs JavaScript.'}
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={
          replacement
            ? `Send a replacement for order ${order.number}?`
            : `Accept the return of order ${order.number}?`
        }
        confirm={action}
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <div className="space-y-2">
            <p>
              Do this once the item is back with the shop, and check every unit first. A unit that
              fails the check is written off, and never goes back on sale.
            </p>
            {order.returnAsked && (
              <p>{`Why the shopper asked: ${RETURN_REASONS[order.returnAsked.reason]}.`}</p>
            )}
            {replacement ? (
              <>
                <p>
                  The shopper chose a replacement of the same item, at no charge. One more of each
                  line is held in stock for it now, and it waits to be shipped.
                </p>
                <p>
                  The payment and the invoice stay as they are: nothing goes back, and no credit
                  note is issued. The shopper gets an email. This cannot be undone.
                </p>
              </>
            ) : (
              <>
                <p>{moneyAfterAccept(order)}</p>
                <p>
                  The invoice is taken back by a credit note, and the shopper gets an email. This
                  cannot be undone.
                </p>
              </>
            )}
          </div>
          <div className="space-y-4 text-foreground">
            {order.lines.map((line, index) => (
              // A line has no id of its own here, and the order never changes its lines.
              <Field
                key={index}
                label={`Units back on sale, ${line.name}${line.choices ? `, ${line.choices}` : ''}`}
                hint={`Of ${line.quantity} ordered. The others are written off.`}
                error={missing.units[index]}
              >
                {(field) => (
                  <Input
                    {...field}
                    value={units[index] ?? ''}
                    inputMode="numeric"
                    disabled={pending}
                    onChange={(event) => {
                      const typed = event.target.value
                      setUnits((were) => were.map((was, at) => (at === index ? typed : was)))
                      if (!wrongIn(typed, line.quantity))
                        setMissing((was) => ({
                          ...was,
                          units: was.units.map((wrong, at) => (at === index ? undefined : wrong)),
                        }))
                    }}
                  />
                )}
              </Field>
            ))}
            <Field
              label="Note for the shop"
              hint="Needed when a unit is written off, to say why. The shopper never sees it."
              error={missing.note}
            >
              {(field) => (
                <Textarea
                  {...field}
                  value={note}
                  rows={2}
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
