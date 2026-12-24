'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { cancelOrder, moneyAfterCancelling } from '@/lib/cancel-order'
import type { ShownOrder } from '@/lib/orders'

type Cancellable = Pick<
  ShownOrder,
  'number' | 'status' | 'paymentMethod' | 'paymentStatus' | 'totalPaise' | 'cancellable'
>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>(['order_status_changed', 'illegal_transition'])

const BEING_CHECKED =
  'We are checking a payment of this order, so it cannot be cancelled just now. Please look again in a few minutes.'

/**
 * "Cancel order" (#137), while the API says that the shopper may cancel the order: until it is packed. It asks first,
 * and says what becomes of the money. The page then loads the order again and says that it is cancelled, also for a
 * screen reader. The server decides everything; this only asks it and tells what it said.
 */
export function CancelOrder({ order }: { order: Cancellable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each question: a second press after an answer that never came is the same cancel.
  const key = useRef('')
  // A second press while the first is worked on does nothing, also before the page shows that it is busy.
  const busy = useRef(false)
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setMistake('')
    setAsking(true)
  }

  async function confirm() {
    if (busy.current) return
    busy.current = true
    setPending(true)
    setMistake('')
    try {
      await cancelOrder(order.number, order.status, key.current)
      setAsking(false)
      setNews('Your order is cancelled.')
      router.refresh()
    } catch (error) {
      setMistake(sentenceOf(error))
      // A refusal stays a refusal, so the question closes. Without an answer, the same key can go again.
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
        setAsking(false)
        if (MOVED_ON.has(error.code)) router.refresh()
      }
    } finally {
      busy.current = false
      setPending(false)
    }
  }

  if (!order.cancellable && !news && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {order.cancellable && (
        <Button kind="outline" aria-disabled={!canPress || undefined} onClick={ask}>
          Cancel order
        </Button>
      )}
      {/* Empty until the order is cancelled, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {order.cancellable && (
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
        <div className="space-y-2">
          <p>We will not pack or send it, and a cancel cannot be undone.</p>
          <p>{moneyAfterCancelling(order)}</p>
          {mistake && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

function sentenceOf(error: unknown): string {
  if (error instanceof ApiError && error.code === 'payment_being_checked') return BEING_CHECKED
  return explain(error)
}

const nothingToWatch = () => () => {}
