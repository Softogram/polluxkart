'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { deliverAsAdmin } from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { formatPaise } from '@/lib/format'
import type { AdminOrder } from '../words'

type Deliverable = Pick<
  AdminOrder,
  'number' | 'status' | 'allowedMoves' | 'paymentMethod' | 'totalPaise'
>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>(['order_status_changed', 'illegal_transition'])

/**
 * "Mark as delivered" (#150), while the API says that an admin may move the order to delivered and it is shipped: the
 * other move to delivered declines a return, which is #151's. It asks first, because the shopper gets an email. The
 * page then loads the order again and says that it is delivered, also for a screen reader. The server decides
 * everything; this only asks it and tells what it said.
 */
export function AdminDeliver({ order }: { order: Deliverable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came is the same delivery.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const allowed = order.status === 'SHIPPED' && order.allowedMoves.includes('DELIVERED')

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setMistake('')
    setAsking(true)
  }

  async function confirm() {
    setPending(true)
    setMistake('')
    try {
      await deliverAsAdmin(order.number, { from: order.status }, key.current)
      setAsking(false)
      setNews('The order is delivered.')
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

  // The news stands while the order is shipped or delivered: after that the page says where it is now.
  const told = order.status === 'SHIPPED' || order.status === 'DELIVERED' ? news : ''
  if (!allowed && !told && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button aria-disabled={!canPress || undefined} onClick={ask}>
          Mark as delivered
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
        title={`Mark order ${order.number} as delivered?`}
        confirm="Mark as delivered"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-2">
          <p>
            Do this once the courier says that the parcel reached the shopper. The shopper gets an
            email that it was delivered.
          </p>
          {order.paymentMethod === 'CASH_ON_DELIVERY' && (
            <p>
              {`The courier collects ${formatPaise(order.totalPaise)} in cash. Record the cash here once the courier has paid it to the shop.`}
            </p>
          )}
          {mistake && asking && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

const nothingToWatch = () => () => {}
