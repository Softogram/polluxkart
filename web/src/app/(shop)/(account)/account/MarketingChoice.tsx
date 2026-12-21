'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'

interface Props {
  /** Whether they asked for offers and news by email, and have not stopped them. */
  given: boolean
  /** The day of their last choice, as the server wrote it. Only a yes names it. */
  since: string | null
}

/**
 * One press says yes, and one press stops. Both buttons look the same, so neither answer is pushed, and
 * there is no box that could be ticked before anybody touched it.
 */
export function MarketingChoice({ given, since }: Props) {
  const router = useRouter()
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [saved, setSaved] = useState(false)

  async function choose() {
    setPending(true)
    setMistake('')
    setSaved(false)
    try {
      await unwrap(
        browserApi.PUT('/api/v1/me/consents/marketing-emails', { body: { given: !given } }),
      )
      setSaved(true)
      router.refresh()
    } catch (error) {
      setMistake(explain(error))
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="space-y-3">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <p>
        {given
          ? `You asked for offers and news by email${since ? ` on ${since}` : ''}.`
          : 'You have not asked for offers and news by email.'}
      </p>
      <Button kind="outline" pending={pending} onClick={() => void choose()}>
        {given ? 'Stop offers and news by email' : 'Send me offers and news by email'}
      </Button>
      <p role="status" className="text-sm">
        {saved && 'Saved.'}
      </p>
    </div>
  )
}
