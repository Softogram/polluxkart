'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { components } from '@/lib/api/schema'
import { readableDay } from '@/lib/dates'
import { ReviewCard } from './ReviewCard'

type Item = components['schemas']['ReviewItem']

/**
 * The next ten published reviews below those of the page, for each press, until there are no more. They exist only in
 * the browser, so their days are written there: no text of the server's can differ from them.
 */
export function MoreReviews({ product, cursor }: { product: string; cursor: string }) {
  const [shown, setShown] = useState<Item[]>([])
  const [next, setNext] = useState<string | null>(cursor)
  const [firstNew, setFirstNew] = useState<number | null>(null)
  const [pending, setPending] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)

  async function more() {
    if (next === null || pending) return
    setPending(true)
    setFailure(null)
    try {
      const page = await unwrap(
        browserApi.GET('/api/v1/reviews', { params: { query: { product, cursor: next } } }),
      )
      setFirstNew(shown.length)
      setShown([...shown, ...page.items])
      setNext(page.nextCursor ?? null)
    } catch (error) {
      setFailure(explain(error))
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="space-y-4">
      {shown.map((item, place) => (
        // The first of the new ones takes the focus, so that the keyboard goes on where the reading does.
        <div
          key={item.id}
          tabIndex={-1}
          ref={place === firstNew ? focus : undefined}
          className="outline-none"
        >
          <ReviewCard item={item} day={readableDay(item.publishedAt)} />
        </div>
      ))}
      {failure && (
        <p role="alert" className="text-sm text-destructive">
          {failure}
        </p>
      )}
      {next !== null && (
        // It stays where it is while the answer comes, so it keeps the focus, and ignores a second press.
        <Button
          kind="outline"
          aria-disabled={pending || undefined}
          aria-busy={pending || undefined}
          onClick={() => void more()}
        >
          Show more reviews
        </Button>
      )}
    </div>
  )
}

const focus = (element: HTMLElement | null) => element?.focus()
