'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { correctTrackingAsAdmin, type CorrectableParcel } from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain, mistakesIn } from '@/lib/api/explain'
import type { AdminOrder } from '../words'

type Correctable = Pick<AdminOrder, 'number' | 'status' | 'correctableParcel'>

/** The parcel as the page shows it: the number that the admin sees, which the correction starts from. */
type Shown = { courier: string; trackingNumber: string }

/**
 * Refusals after which the page loads the order again, to show the parcel as it is now: delivered or come back, or with
 * a number that somebody else corrected.
 */
const LOAD_AGAIN = new Set<string>([
  'tracking_number_changed',
  'tracking_not_correctable',
  'order_status_changed',
])

/** The words of each parcel: the sale's, and the replacement of a returned order (#435). */
const WORDS = {
  SALE: {
    title: (number: string) => `Correct the tracking number of order ${number}?`,
    news: 'The tracking number is corrected. The shopper gets an email with the right number and link.',
  },
  REPLACEMENT: {
    title: (number: string) => `Correct the tracking number of the replacement of order ${number}?`,
    news: 'The tracking number of the replacement is corrected. The shopper gets an email with the right number and link.',
  },
} as const

/** As many signs as a tracking number has, counted as the browser counts them. */
const LONGEST_NUMBER = 40

/**
 * "Correct the tracking number" (#453), in the box of the parcel on its way, while the API names it as the parcel that
 * may be corrected. It asks for the right number, and the API then keeps both numbers in the history, shows the right
 * one and its link everywhere, and emails the shopper once. The courier stays as it is.
 *
 * It sends the status and the number that the page showed. A parcel delivered since, or a number that somebody else
 * corrected since, is refused, and the page loads the order again.
 *
 * @param parcel the parcel as the page shows it
 * @param replacement the replacement's parcel, not the sale's
 */
export function AdminCorrectTracking({
  order,
  parcel,
  replacement = false,
}: {
  order: Correctable
  parcel: Shown
  replacement?: boolean
}) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [trackingNumber, setTrackingNumber] = useState('')
  const [missing, setMissing] = useState<string | undefined>(undefined)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came is the same correction.
  const key = useRef('')
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const which: CorrectableParcel = replacement ? 'REPLACEMENT' : 'SALE'
  const words = WORDS[which]
  const allowed = order.correctableParcel === which

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setTrackingNumber('')
    setMissing(undefined)
    setMistake('')
    setNews('')
    setAsking(true)
  }

  async function confirm() {
    if (pending) return
    if (trackingNumber.trim() === '') {
      setMissing('Please type the right tracking number.')
      return
    }
    setPending(true)
    setMistake('')
    try {
      await correctTrackingAsAdmin(
        order.number,
        { from: order.status, was: parcel.trackingNumber, trackingNumber },
        key.current,
      )
      setAsking(false)
      setNews(words.news)
      router.refresh()
    } catch (error) {
      const found = mistakesIn(error, ['trackingNumber', 'number'] as const)
      const onNumber = found.fields.trackingNumber ?? found.fields.number
      if (onNumber) {
        setMissing(onNumber)
        return
      }
      setMistake(explain(error))
      // A refusal stays a refusal, so the dialog closes, and the next one has a key of its own. Without an answer, the
      // same key can go again.
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
        setAsking(false)
        if (LOAD_AGAIN.has(error.code)) router.refresh()
      }
    } finally {
      setPending(false)
    }
  }

  if (!allowed && !news && !mistake) return null

  return (
    <div className="space-y-2 pt-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button kind="outline" aria-disabled={!canPress || undefined} onClick={ask}>
          Correct the tracking number
        </Button>
      )}
      {/* Empty until the number is corrected, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Correcting a tracking number needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={words.title(order.number)}
        confirm="Correct the number"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <p className="wrap-anywhere">
            {`It left with ${parcel.courier}, tracking number ${parcel.trackingNumber}.`}
          </p>
          <p>
            The courier stays as it is. The shopper gets an email with the right number and link,
            and the history keeps both numbers.
          </p>
          <div className="text-foreground">
            <Field
              label="Right tracking number"
              hint="As the courier's receipt shows it."
              error={missing}
            >
              {(field) => (
                <Input
                  {...field}
                  value={trackingNumber}
                  maxLength={LONGEST_NUMBER}
                  autoComplete="off"
                  spellCheck={false}
                  disabled={pending}
                  onChange={(event) => {
                    setTrackingNumber(event.target.value)
                    if (event.target.value.trim() !== '') setMissing(undefined)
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
