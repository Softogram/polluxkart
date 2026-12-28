'use client'

import { useEffect, useRef, useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { TextLink } from '@/components/ui/TextLink'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { components } from '@/lib/api/schema'
import { notPublishedBecause, STATUS, starsInWords } from '@/lib/review-words'
import { signInAddress } from '@/lib/sign-in'
import { useVisitor } from '@/lib/visitor'
import { ReviewForm } from './ReviewForm'
import { Stars } from './Stars'

type Mine = components['schemas']['MyReviewAnswer']
type Own = components['schemas']['MyReviewOwn']

type Known =
  | { is: 'asking' }
  | { is: 'mine'; mine: Mine }
  // An admin's account writes no reviews, so that every review comes from a shopper.
  | { is: 'admin' }
  | { is: 'failed'; text: string }

/**
 * The visitor's own review of the product, which their browser asks for after the page came, so the page stays the
 * same for everybody. Only a shopper who received the product may write one, and it waits for an admin.
 */
export function MyReview({ product }: { product: string }) {
  const visitor = useVisitor()
  const signedIn = visitor?.signedIn === true
  const [known, setKnown] = useState<Known>({ is: 'asking' })
  const [writing, setWriting] = useState(false)
  const [asking, setAsking] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const [news, setNews] = useState<string | null>(null)
  // What takes the place of a pressed button differs, and the heading above them stays: it takes the focus.
  const heading = useRef<HTMLHeadingElement>(null)
  const toHeading = () => heading.current?.focus()

  useEffect(() => {
    if (!signedIn) return
    let gone = false
    unwrap(
      browserApi.GET('/api/v1/reviews/mine/{product}', { params: { path: { product } } }),
    ).then(
      (mine) => !gone && setKnown(mine.reviewer ? { is: 'mine', mine } : { is: 'admin' }),
      (error: unknown) => !gone && setKnown({ is: 'failed', text: explain(error) }),
    )
    return () => {
      gone = true
    }
  }, [signedIn, product])

  // Nobody knows yet who is here: nothing, rather than a sentence that changes a moment later.
  if (visitor === null) return null
  if (!signedIn) {
    return (
      <p>
        Bought this here?{' '}
        <TextLink href={signInAddress(location.pathname + location.search)}>
          Sign in to write a review
        </TextLink>
        .
      </p>
    )
  }
  if (known.is === 'asking') return null
  if (known.is === 'admin') {
    return <p>Only shoppers write reviews. The shop&apos;s own accounts write none.</p>
  }
  if (known.is === 'failed') {
    return (
      <p role="alert" className="text-sm text-destructive">
        {known.text}
      </p>
    )
  }

  const { received, review } = known.mine
  const saved = (own: Own) => {
    setKnown({ is: 'mine', mine: { reviewer: true, received: true, review: own } })
    setWriting(false)
    // The status below says what happens next, so the news does not say it again.
    setNews('Thank you. Your review is saved.')
    toHeading()
  }

  function write() {
    setNews(null)
    setWriting(true)
    toHeading()
  }

  async function remove() {
    setDeleting(true)
    try {
      await unwrap(
        browserApi.DELETE('/api/v1/reviews/mine/{product}', { params: { path: { product } } }),
      )
      setKnown({ is: 'mine', mine: { reviewer: true, received, review: null } })
      setNews('Your review is deleted.')
      setAsking(false)
      toHeading()
    } catch (error) {
      setAsking(false)
      setNews(explain(error))
    } finally {
      setDeleting(false)
    }
  }

  return (
    <section aria-labelledby="my-review" className="space-y-4 rounded-lg border border-border p-4">
      <h3 id="my-review" ref={heading} tabIndex={-1} className="text-lg font-semibold outline-none">
        Your review
      </h3>
      <p role="status" className="empty:hidden">
        {news}
      </p>
      {writing ? (
        <ReviewForm
          product={product}
          review={review ?? null}
          shownAs={visitor.name?.trim().split(/\s+/)[0] ?? ''}
          onSaved={saved}
          onCancel={() => {
            setWriting(false)
            toHeading()
          }}
        />
      ) : review ? (
        <>
          <Kept review={review} />
          <div className="flex flex-wrap gap-2">
            <Button kind="outline" onClick={write}>
              Change
            </Button>
            <Button kind="outline" onClick={() => setAsking(true)}>
              Delete
            </Button>
          </div>
          <ConfirmDialog
            open={asking}
            title="Delete your review?"
            confirm="Delete the review"
            pending={deleting}
            onConfirm={() => void remove()}
            onClose={() => setAsking(false)}
          >
            {review.status === 'PUBLISHED'
              ? 'It goes from this page at once. You can write a new one afterwards, which is checked again.'
              : 'Nobody has read it yet. You can write a new one afterwards.'}
          </ConfirmDialog>
        </>
      ) : received ? (
        <Button onClick={write}>Write a review</Button>
      ) : (
        <p>Only shoppers who received this product can review it.</p>
      )}
    </section>
  )
}

/** The review as it was saved, with what its status means, and why the shop did not publish it (#161). */
function Kept({ review }: { review: Own }) {
  const { rating, title, text, shownAs, status, rejectionReason } = review
  const meaning =
    status === 'REJECTED'
      ? `${notPublishedBecause(rejectionReason)} ${STATUS[status].meaning}`
      : STATUS[status].meaning
  return (
    <div className="space-y-2">
      <p className="font-medium">
        {STATUS[status].word}. <span className="font-normal">{meaning}</span>
      </p>
      <Stars filled={rating}>{`${starsInWords(rating)} out of 5`}</Stars>
      <p className="font-semibold break-words">{title}</p>
      <p className="break-words whitespace-pre-line">{text}</p>
      <p className="text-sm text-muted-foreground break-words">Shown as {shownAs}</p>
    </div>
  )
}
