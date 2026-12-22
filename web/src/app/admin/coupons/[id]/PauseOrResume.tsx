'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { Coupon } from '@/lib/coupons'

/**
 * Pauses a coupon, or lets checkout take it again. It asks nothing first, because one press undoes it, and an order
 * that is placed keeps its discount either way. The page then shows what holds now.
 */
export function PauseOrResume({ coupon }: { coupon: Pick<Coupon, 'id' | 'status'> }) {
  const router = useRouter()
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  const [pending, startTransition] = useTransition()

  const change = (status: Coupon['status']) => {
    setMistake('')
    setNews('')
    startTransition(async () => {
      try {
        await unwrap(
          browserApi.PUT('/api/v1/admin/promotions/coupons/{id}/status', {
            params: { path: { id: coupon.id } },
            body: { status },
          }),
        )
        setNews(
          status === 'PAUSED'
            ? 'Paused. Checkout no longer takes it.'
            : 'Running again. Checkout takes it on the days that it has.',
        )
        router.refresh()
      } catch (error) {
        setMistake(explain(error))
      }
    })
  }

  return (
    <div className="space-y-4">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {coupon.status === 'ACTIVE' ? (
        <Button kind="outline" pending={pending} onClick={() => change('PAUSED')}>
          Pause the coupon
        </Button>
      ) : (
        <Button kind="outline" pending={pending} onClick={() => change('ACTIVE')}>
          Let checkout take it again
        </Button>
      )}
      {/* Empty until something happened, and then read out. */}
      <p role="status" className="text-sm empty:hidden">
        {news}
      </p>
    </div>
  )
}
