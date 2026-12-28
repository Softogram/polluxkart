'use client'

import { useRouter } from 'next/navigation'
import { useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Select } from '@/components/ui/Field'
import { publishAsAdmin, rejectAsAdmin, type AdminReview } from '@/lib/admin-reviews'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { NEVER_A_REASON, REASONS, type Reason } from '@/lib/review-words'

type Decidable = Pick<AdminReview, 'id' | 'status' | 'revision' | 'rejectionReason'>

/** Refusals after which the page loads the review again, to show where it stands now. */
const MOVED_ON = new Set<string>(['review_changed', 'review_decided', 'review_not_found'])

const CHOICES = Object.entries(REASONS) as [Reason, { label: string }][]

/** What the dialog asks, for each status that it starts from. */
const ASKING = {
  PENDING: {
    title: 'Do not publish this review?',
    confirm: 'Do not publish',
    about: 'Nobody but its shopper sees it. They read the reason beside it, and can change it.',
    done: 'Not published. Its shopper reads why.',
  },
  PUBLISHED: {
    title: 'Take this review down?',
    confirm: 'Take it down',
    about:
      "It leaves the product's page at once, and no longer counts in its stars. Its shopper reads the reason.",
    done: "Taken down. It left the product's page.",
  },
  REJECTED: {
    title: 'Change the reason?',
    confirm: 'Save the reason',
    about: 'Its shopper reads the new reason beside it.',
    done: 'The reason is changed.',
  },
} as const

/**
 * What an admin decides about a review (#161): "Publish" at once, or "Do not publish", "Take down" and "Change the
 * reason", which ask for one of the four reasons first. Each sends the status and the revision that this page showed,
 * so the API refuses a decision about words that changed meanwhile. The page then loads the review again and says
 * what happened, also for a screen reader. The server decides everything; this only asks it and tells what it said.
 */
export function Decide({ review }: { review: Decidable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState<'publish' | 'reject' | null>(null)
  const [reason, setReason] = useState<Reason | ''>('')
  const [missing, setMissing] = useState('')
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const { status } = review
  const words = ASKING[status]

  async function decide(kind: 'publish' | 'reject', done: string) {
    setPending(kind)
    setMistake('')
    try {
      const { id, revision } = review
      if (kind === 'publish') {
        // Only a review that waits or was not published can be published.
        if (status === 'PUBLISHED') return
        await publishAsAdmin(id, { from: status, revision })
      } else {
        await rejectAsAdmin(id, { from: status, revision, reason: reason as Reason })
      }
      setAsking(false)
      setNews(done)
      router.refresh()
    } catch (error) {
      setMistake(explain(error))
      // A refusal stays a refusal, so the dialog closes. Without an answer, the same decision can go again.
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
        setAsking(false)
        if (MOVED_ON.has(error.code)) router.refresh()
      }
    } finally {
      setPending(null)
    }
  }

  function publish() {
    if (!canPress || pending) return
    setNews('')
    void decide('publish', "Published. It stands on the product's page now.")
  }

  function ask() {
    if (!canPress || pending) return
    setNews('')
    setMistake('')
    setMissing('')
    // Another reason than the one that it has, when it has one.
    setReason('')
    setAsking(true)
  }

  function confirm() {
    if (reason === '') {
      setMissing('Please choose why.')
      return
    }
    void decide('reject', words.done)
  }

  const choices =
    status === 'REJECTED' ? CHOICES.filter(([value]) => value !== review.rejectionReason) : CHOICES

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      <div className="flex flex-wrap gap-2">
        {status !== 'PUBLISHED' && (
          <Button
            aria-disabled={!canPress || undefined}
            pending={pending === 'publish'}
            onClick={publish}
          >
            Publish
          </Button>
        )}
        <Button kind="outline" aria-disabled={!canPress || undefined} onClick={ask}>
          {status === 'PENDING'
            ? 'Do not publish'
            : status === 'PUBLISHED'
              ? 'Take down'
              : 'Change the reason'}
        </Button>
      </div>
      {/* Empty until a decision is made, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      <p className="hidden text-sm text-muted-foreground noscript:block">
        Deciding needs JavaScript.
      </p>
      <ConfirmDialog
        open={asking}
        title={words.title}
        confirm={words.confirm}
        pending={pending === 'reject'}
        onConfirm={confirm}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <p>{words.about}</p>
          <div className="text-foreground">
            <Field label="Why" hint={NEVER_A_REASON} error={missing || undefined}>
              {(field) => (
                <Select
                  {...field}
                  value={reason}
                  disabled={pending !== null}
                  onChange={(event) => {
                    setReason(event.target.value as Reason | '')
                    // Chosen now, so it is no longer missing.
                    setMissing('')
                  }}
                >
                  <option value="">Choose why</option>
                  {choices.map(([value, { label }]) => (
                    <option key={value} value={value}>
                      {label}
                    </option>
                  ))}
                </Select>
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
