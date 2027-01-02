'use client'

import { useRouter } from 'next/navigation'
import { useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert, Radio } from '@/components/ui/Field'
import { publishAsAdmin, rejectAsAdmin, type AdminReview } from '@/lib/admin-reviews'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { NEVER_A_REASON, REASONS, type Reason } from '@/lib/review-words'
import { Deciding } from '../../Look'

/** Refusals after which the page loads the queue again, to show where it stands now. */
const MOVED_ON = new Set<string>(['review_changed', 'review_decided', 'review_not_found'])

const CHOICES = Object.entries(REASONS) as [Reason, { label: string }][]

/**
 * The decision about the review at the head of the queue (look B of #428): "Publish, and show the next", or one of the
 * four reasons and "Do not publish", right below the words, with no window in between. Each sends the revision that
 * the page showed, so the API refuses a decision about words that changed meanwhile. The page then loads the queue
 * again, with the next review in its place, and says what happened, also for a screen reader.
 */
export function DecideHere({ review }: { review: Pick<AdminReview, 'id' | 'revision'> }) {
  const router = useRouter()
  const [pending, setPending] = useState<'publish' | 'reject' | null>(null)
  const [reason, setReason] = useState<Reason | ''>('')
  const [shown, setShown] = useState(review.id)
  const [missing, setMissing] = useState('')
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  // The next review begins without a reason.
  if (shown !== review.id) {
    setShown(review.id)
    setReason('')
    setMissing('')
  }

  async function decide(kind: 'publish' | 'reject', done: string) {
    setPending(kind)
    setMistake('')
    setNews('')
    try {
      const { id, revision } = review
      if (kind === 'publish') await publishAsAdmin(id, { from: 'PENDING', revision })
      else await rejectAsAdmin(id, { from: 'PENDING', revision, reason: reason as Reason })
      setNews(done)
      router.refresh()
    } catch (error) {
      setMistake(explain(error))
      if (error instanceof ApiError && MOVED_ON.has(error.code)) router.refresh()
    } finally {
      setPending(null)
    }
  }

  function publish() {
    if (!canPress || pending) return
    void decide('publish', 'Published. The next review that waits stands here now.')
  }

  function reject() {
    if (!canPress || pending) return
    if (reason === '') {
      setMissing('Please choose why.')
      return
    }
    void decide('reject', 'Not published. Its shopper reads why. The next review stands here now.')
  }

  return (
    <Deciding title="Are the words all right?">
      <p className="text-sm">{NEVER_A_REASON}</p>
      <Button
        size="phoneWide"
        aria-disabled={!canPress || undefined}
        pending={pending === 'publish'}
        onClick={publish}
      >
        Publish, and show the next
      </Button>
      <div className="space-y-3 border-t border-border pt-4">
        <fieldset aria-describedby={missing ? `${review.id}missing` : undefined}>
          <legend className="text-sm font-semibold">
            Or do not publish it, because it has or is:
          </legend>
          {CHOICES.map(([value, { label }]) => (
            <Radio
              key={value}
              name="reason"
              value={value}
              checked={reason === value}
              onChange={() => {
                setReason(value)
                setMissing('')
              }}
              label={label}
            />
          ))}
        </fieldset>
        {missing && (
          <p id={`${review.id}missing`} className="text-sm text-destructive">
            {missing}
          </p>
        )}
        <p className="text-sm">Its shopper reads the reason beside it, and can change it.</p>
        <Button
          kind="outline"
          aria-disabled={!canPress || undefined}
          pending={pending === 'reject'}
          onClick={reject}
        >
          Do not publish
        </Button>
      </div>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {/* Empty until a decision is made, and then read out. */}
      <p role="status" className="text-sm font-medium empty:hidden">
        {news}
      </p>
      <p className="hidden text-sm text-muted-foreground noscript:block">
        Deciding needs JavaScript.
      </p>
    </Deciding>
  )
}

const nothingToWatch = () => () => {}
