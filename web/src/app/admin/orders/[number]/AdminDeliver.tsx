'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { deliverAsAdmin, deliverReplacementAsAdmin } from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain, mistakesIn } from '@/lib/api/explain'
import { readableDate } from '@/lib/dates'
import { formatPaise } from '@/lib/format'
import type { AdminOrder } from '../words'
import { MAY } from './steps'

type Deliverable = Pick<
  AdminOrder,
  'number' | 'status' | 'allowedMoves' | 'paymentMethod' | 'totalPaise' | 'deliveryDays'
>

/**
 * What is wrong with the day that the admin gave, before it goes (#455), or nothing. The API checks the same days and
 * has the last word: these are the days that it offered when the page was loaded.
 */
export function dayMistakeOf(day: string, days: Deliverable['deliveryDays']): string | undefined {
  if (day === '') return 'Please give the day on which the courier delivered it.'
  if (days && day < days.earliest)
    return `It left the shop on ${readableDate(days.earliest)}, so it was delivered on that day or later.`
  if (days && day > days.latest)
    return 'This day has not come yet. Please give today or an earlier day.'
  return undefined
}

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>(['order_status_changed', 'illegal_transition'])

/**
 * The words of each kind of parcel: the sale's (#150), and the replacement of an order whose return was accepted with
 * one (#435), which brings no cash to collect.
 */
const WORDS = {
  sale: {
    from: 'SHIPPED',
    to: 'DELIVERED',
    button: 'Mark as delivered',
    title: (number: string) => `Mark order ${number} as delivered?`,
    what: 'Do this once the courier says that the parcel reached the shopper. The shopper gets an email that it was delivered on that day.',
    hint: 'The day on which the courier delivered it, in India. The days to ask for a return count from this day.',
    news: 'The order is delivered.',
  },
  replacement: {
    from: 'REPLACEMENT_SHIPPED',
    to: 'REPLACED',
    button: 'Mark the replacement as delivered',
    title: (number: string) => `Mark the replacement of order ${number} as delivered?`,
    what: 'Do this once the courier says that the replacement reached the shopper. The shopper gets an email that it was delivered on that day.',
    hint: 'The day on which the courier delivered it, in India.',
    news: 'The replacement is delivered.',
  },
} as const

/**
 * "Mark as delivered" (#150), while the API says that an admin may move the order to delivered and it is shipped: the
 * other move to delivered declines a return, which is #151's. It asks first, because the shopper gets an email, and
 * asks the day on which the courier delivered it (#455): today first, and any day from the one on which it left. A
 * wrong day is said under the field, and the dialog stays. The page then loads the order again and says that it is
 * delivered, also for a screen reader. The server decides everything; this only asks it and tells what it said. With
 * `replacement`, "Mark the replacement as delivered" while the replacement is on its way (#435).
 */
export function AdminDeliver({
  order,
  replacement = false,
}: {
  order: Deliverable
  replacement?: boolean
}) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [day, setDay] = useState('')
  const [dayMistake, setDayMistake] = useState<string | undefined>()
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came is the same delivery.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const words = replacement ? WORDS.replacement : WORDS.sale
  const allowed = MAY.deliver(order, replacement)

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setMistake('')
    setDay(order.deliveryDays?.latest ?? '')
    setDayMistake(undefined)
    setAsking(true)
  }

  async function confirm() {
    if (pending) return
    const wrong = dayMistakeOf(day, order.deliveryDays)
    if (wrong) {
      setDayMistake(wrong)
      return
    }
    setPending(true)
    setMistake('')
    try {
      await (replacement ? deliverReplacementAsAdmin : deliverAsAdmin)(
        order.number,
        { from: order.status, deliveredOn: day },
        key.current,
      )
      setAsking(false)
      setNews(words.news)
      router.refresh()
    } catch (error) {
      // A day that the API refused wrote nothing, so the same key may go again with another day.
      const onDay = mistakesIn(error, ['deliveredOn'] as const).fields.deliveredOn
      if (onDay) {
        setDayMistake(onDay)
        return
      }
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

  // The news stands while the order is shipped or delivered: after that the page says where it is now.
  const told = order.status === words.from || order.status === words.to ? news : ''
  if (!allowed && !told && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button aria-disabled={!canPress || undefined} onClick={ask}>
          {words.button}
        </Button>
      )}
      {/* Empty until the order is delivered, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {told}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Marking an order as delivered needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={words.title(order.number)}
        confirm={words.button}
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <div className="space-y-2">
            <p>{words.what}</p>
            {!replacement && order.paymentMethod === 'CASH_ON_DELIVERY' && (
              <p>
                {`The courier collects ${formatPaise(order.totalPaise)} in cash. Record the cash here once the courier has paid it to the shop.`}
              </p>
            )}
          </div>
          <div className="text-foreground">
            <Field label="Delivered on" hint={words.hint} error={dayMistake}>
              {(field) => (
                <Input
                  {...field}
                  type="date"
                  name="deliveredOn"
                  required
                  value={day}
                  min={order.deliveryDays?.earliest}
                  max={order.deliveryDays?.latest}
                  disabled={pending}
                  onChange={(event) => {
                    setDay(event.target.value)
                    setDayMistake(undefined)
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
