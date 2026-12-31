'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { recordCashAsAdmin } from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { formatPaise } from '@/lib/format'
import type { AdminOrder } from '../words'
import { MAY } from './steps'

type Recordable = Pick<AdminOrder, 'number' | 'mayRecordCash' | 'totalPaise'>

/** Refusals after which the page loads the order again, to show where its cash stands now. */
const MOVED_ON = new Set<string>([
  'cash_collected_already',
  'order_not_delivered',
  'not_paid_in_cash',
])

/**
 * "Record the cash" (#150), while the API says that an admin may record the cash of the order: paid in cash, its cash
 * not recorded, and delivered. It asks first, because the record is made once and stays. The page then loads the
 * order again and says that the cash is recorded, also for a screen reader. The server decides everything; this only
 * asks it and tells what it said.
 */
export function AdminCash({ order }: { order: Recordable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came records nothing more.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const allowed = MAY.recordCash(order)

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
      await recordCashAsAdmin(order.number, key.current)
      setAsking(false)
      setNews('The cash is recorded.')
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

  if (!allowed && !news && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && (
        <Button aria-disabled={!canPress || undefined} onClick={ask}>
          Record the cash
        </Button>
      )}
      {/* Empty until the cash is recorded, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {allowed && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Recording the cash needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Record the cash of order ${order.number}?`}
        confirm="Record the cash"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-2">
          <p>
            {`Record it once the courier has paid the shop ${formatPaise(order.totalPaise)} for this order. It is recorded once, with your name, and stays.`}
          </p>
          {mistake && asking && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

const nothingToWatch = () => () => {}
