'use client'

import { useState, type ReactNode } from 'react'
import { Button } from '@/components/ui/Button'
import { NewTitle } from '@/components/ui/NewTitle'
import { explain } from '@/lib/api/explain'

interface Props {
  children: ReactNode
  onAgain: () => Promise<unknown>
  onBack: () => void
}

/**
 * Takes the place of a form that sent an email. It must say the same whether the address has an account
 * or not. Only the email tells.
 */
export function LookIntoYourInbox({ children, onAgain, onBack }: Props) {
  const [news, setNews] = useState('')
  const [pending, setPending] = useState(false)

  async function sendAgain() {
    setPending(true)
    setNews(await onAgain().then(() => 'We sent it again.', explain))
    setPending(false)
  }

  return (
    <>
      <NewTitle>Look into your inbox</NewTitle>
      <p>{children}</p>
      <p className="text-sm text-muted-foreground">
        Nothing there after a few minutes? Look into the spam folder too.
      </p>
      <div className="flex flex-wrap gap-2">
        <Button kind="outline" pending={pending} onClick={() => void sendAgain()}>
          Send it again
        </Button>
        <Button kind="ghost" onClick={onBack}>
          Use another address
        </Button>
      </div>
      <p role="status" className="text-sm">
        {news}
      </p>
    </>
  )
}
