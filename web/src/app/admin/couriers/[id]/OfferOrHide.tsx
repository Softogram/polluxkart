'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { Courier } from '../CourierForm'

/**
 * Hides a courier from new parcels, or offers it again. It asks nothing first, because one press undoes
 * it and nothing is lost. The page then shows what holds now.
 */
export function OfferOrHide({ courier }: { courier: Pick<Courier, 'id' | 'status'> }) {
  const router = useRouter()
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  const [pending, startTransition] = useTransition()

  const change = (status: Courier['status']) => {
    setMistake('')
    setNews('')
    startTransition(async () => {
      try {
        await unwrap(
          browserApi.PUT('/api/v1/admin/shipping/couriers/{id}/status', {
            params: { path: { id: courier.id } },
            body: { status },
          }),
        )
        setNews(
          status === 'HIDDEN'
            ? 'Hidden. It is no longer offered for new parcels.'
            : 'Offered again for new parcels.',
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
      {courier.status === 'OFFERED' ? (
        <Button kind="outline" pending={pending} onClick={() => change('HIDDEN')}>
          Hide the courier
        </Button>
      ) : (
        <Button kind="outline" pending={pending} onClick={() => change('OFFERED')}>
          Offer the courier again
        </Button>
      )}
      {/* Empty until something happened, and then read out. */}
      <p role="status" className="text-sm empty:hidden">
        {news}
      </p>
    </div>
  )
}
