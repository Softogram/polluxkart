'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { packAsAdmin } from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { AdminOrder } from '../words'
import { MAY } from './steps'

type Packable = Pick<AdminOrder, 'number' | 'status' | 'allowedMoves'>

/** Refusals after which the page loads the order again, to show where it stands now. */
const MOVED_ON = new Set<string>(['order_status_changed', 'illegal_transition'])

/**
 * "Mark as packed" (#149), while the API says that an admin may pack the order: once it is confirmed. It asks first,
 * because the shopper can no longer cancel a packed order. The page then loads the order again and says that it is
 * packed, also for a screen reader. The server decides everything; this only asks it and tells what it said.
 */
export function AdminPack({ order }: { order: Packable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came is the same packing.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const allowed = MAY.pack(order)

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
      await packAsAdmin(order.number, { from: order.status }, key.current)
      setAsking(false)
      setNews('The order is packed.')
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

  // The news stands until the order moved on from packed: the page then says where it is now, such as shipped.
  const told = order.status === 'CONFIRMED' || order.status === 'PACKED' ? news : ''
  if (!allowed && !told && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button aria-disabled={!canPress || undefined} onClick={ask}>
          Mark as packed
        </Button>
      )}
      {/* Empty until the order is packed, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {told}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Packing needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Mark order ${order.number} as packed?`}
        confirm="Mark as packed"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-2">
          <p>
            Once it is packed, the shopper can no longer cancel it. You can still cancel it here.
          </p>
          {mistake && asking && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

const nothingToWatch = () => () => {}
