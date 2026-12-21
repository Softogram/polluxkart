'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { Account } from '../words'

/**
 * Disables a shopper's account, after a question, or enables it again. The page then shows what
 * holds now.
 */
export function StatusButton({ account }: { account: Pick<Account, 'id' | 'email' | 'status'> }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  const [pending, startTransition] = useTransition()

  const change = (status: Account['status']) => {
    setAsking(false)
    setMistake('')
    setNews('')
    startTransition(async () => {
      try {
        await unwrap(
          browserApi.PUT('/api/v1/admin/users/{id}/status', {
            params: { path: { id: account.id } },
            body: { status },
          }),
        )
        setNews(
          status === 'DISABLED'
            ? 'Disabled. They are signed out everywhere.'
            : 'Enabled. They can sign in again.',
        )
        router.refresh()
      } catch (error) {
        setMistake(explain(error))
      }
    })
  }

  return (
    <div>
      <div className="space-y-4">
        {mistake && <FormAlert>{mistake}</FormAlert>}
        {account.status === 'ACTIVE' ? (
          <Button kind="outline" pending={pending} onClick={() => setAsking(true)}>
            Disable this account
          </Button>
        ) : (
          <Button kind="outline" pending={pending} onClick={() => change('ACTIVE')}>
            Enable this account
          </Button>
        )}
      </div>
      {/* Empty until something happened, and then read out. It takes no room before. */}
      <p role="status" className="text-sm not-empty:mt-4">
        {news}
      </p>
      <ConfirmDialog
        open={asking}
        title="Disable this account?"
        confirm="Disable the account"
        onConfirm={() => change('DISABLED')}
        onClose={() => setAsking(false)}
      >
        <p className="wrap-anywhere">
          {`${account.email} is signed out everywhere at once, and cannot sign in until an admin enables the account again. We do not tell them by email.`}
        </p>
      </ConfirmDialog>
    </div>
  )
}
