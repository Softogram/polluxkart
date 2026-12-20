'use client'

import { useRouter } from 'next/navigation'
import { useTransition } from 'react'
import { Button } from '@/components/ui/Button'

/** Tries again when somebody presses it, and never by itself. */
export function RetryButton({ onRetry }: { onRetry?: () => unknown }) {
  const router = useRouter()
  const [pending, startTransition] = useTransition()

  return (
    <Button
      pending={pending}
      onClick={() =>
        startTransition(async () => {
          if (onRetry) await onRetry()
          else router.refresh()
        })
      }
    >
      Try again
    </Button>
  )
}
