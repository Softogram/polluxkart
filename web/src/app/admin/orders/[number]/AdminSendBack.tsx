'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input, Textarea } from '@/components/ui/Field'
import { moneyAfterSendBack, sendBackAsAdmin } from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { AdminOrder } from '../words'

type Returnable = Pick<
  AdminOrder,
  'number' | 'status' | 'paymentMethod' | 'allowedMoves' | 'refundIfSentBackPaise' | 'lines'
>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>(['order_status_changed', 'illegal_transition'])

/** As many characters as the API keeps of a note, counted as the browser counts them. */
const LONGEST_NOTE = 500

/** A whole number with nothing else, spaces at its ends allowed. */
const WHOLE = /^\s*\d{1,5}\s*$/

/**
 * "Record as come back" (#152), while the API says that an admin may move the order to RTO (return to origin: the
 * courier brought the parcel back undelivered) and it is shipped. It asks how many units of each line passed the
 * shop's check, filled with every unit, and a note for the shop when any is written off. It names the money that goes
 * back, and that the invoice is taken back. The page then loads the order again and says that the parcel came back,
 * also for a screen reader. The server decides everything; this only asks it and tells what it said.
 */
export function AdminSendBack({ order }: { order: Returnable }) {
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
  // One key for each dialog: a second press after an answer that never came is the same recording. A second press
  // while the first is worked on cannot happen: the dialog switches its button off until the answer comes.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const allowed = order.status === 'SHIPPED' && order.allowedMoves.includes('RTO')

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setUnits(order.lines.map(({ quantity }) => String(quantity)))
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
      await sendBackAsAdmin(
        order.number,
        { from: order.status, unitsBack: back, note: note.trim() === '' ? null : note },
        key.current,
      )
      setAsking(false)
      setNews('The parcel is recorded as come back.')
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

  // The news stands while the order is shipped or came back: after that the page says where it is now.
  const told = order.status === 'SHIPPED' || order.status === 'RTO' ? news : ''
  if (!allowed && !told && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button kind="outline" aria-disabled={!canPress || undefined} onClick={ask}>
          Record as come back
        </Button>
      )}
      {/* Empty until the parcel is recorded, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {told}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Recording a parcel as come back needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Did the parcel of order ${order.number} come back?`}
        confirm="Record as come back"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <div className="space-y-2">
            <p>
              Do this once the courier has brought the parcel back undelivered, and check every unit
              first. A unit that fails the check is written off, and never goes back on sale.
            </p>
            <p>{moneyAfterSendBack(order)}</p>
            <p>
              The invoice is taken back by a credit note, and the shopper gets an email. This cannot
              be undone.
            </p>
          </div>
          <div className="space-y-4 text-foreground">
            {order.lines.map((line, index) => (
              // A line has no id of its own here, and the order never changes its lines.
              <Field
                key={index}
                label={`Units back on sale, ${line.name}${line.choices ? `, ${line.choices}` : ''}`}
                hint={`Of ${line.quantity} sent. The others are written off.`}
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
