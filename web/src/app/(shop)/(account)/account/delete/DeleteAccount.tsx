'use client'

import { useRouter } from 'next/navigation'
import { useState, type ReactNode } from 'react'
import { GoogleLink } from '@/components/GoogleLink'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert } from '@/components/ui/Field'
import { NewTitle } from '@/components/ui/NewTitle'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { ApiError, unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { openAnew } from '@/lib/open-anew'

type Deletion = components['schemas']['AccountDeletionView']
type Unfinished = Deletion['orders'][number]

/** Why an order stands in the way, and what ends that. A new reason of the API fails the type check. */
const REASONS: Record<Unfinished['reason'], string> = {
  NOT_PAID:
    'waits for its payment. Pay it or cancel it on its page. If you do neither, it is soon cancelled by itself.',
  NOT_DELIVERED:
    'is not delivered yet. Wait until you have it, or cancel it on its page while that is still possible.',
  COMING_BACK: 'is on its way back to us. Wait until the return is finished.',
  MONEY_COMING_BACK: 'has money on its way back to you. Wait until we have sent it.',
}

interface Props extends Deletion {
  email: string
  /** What the page says between the orders in the way and the form. */
  children: ReactNode
}

/**
 * Deletes the account (#167). An order that is not finished stands in the way, and is shown first instead of the
 * form. Otherwise the shopper shows that it is they, is asked once more, and the account is gone at once. The server
 * decides everything: after each refusal the page asks again what stands in the way and what is wanted.
 */
export function DeleteAccount({ email, confirmWith, orders, children }: Props) {
  const router = useRouter()
  const [refused, setRefused] = useState(false)
  const [answer, setAnswer] = useState<(yes: boolean) => void>()
  const answered = (yes: boolean) => {
    answer?.(yes)
    setAnswer(undefined)
  }

  const withPassword = confirmWith === 'PASSWORD'
  const { form, mistakes, pending } = useForm(
    withPassword ? (['currentPassword'] as const) : [],
    async ({ currentPassword }) => {
      const isMeant = await new Promise<boolean>((resolve) => setAnswer(() => resolve))
      if (!isMeant) return
      try {
        await unwrap(
          browserApi.POST('/api/v1/me/deletion', {
            body: { currentPassword: currentPassword ?? null },
          }),
        )
      } catch (error) {
        if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
          setRefused(true)
          router.refresh()
        }
        throw error
      }
      await openAnew('/account/deleted')
    },
  )

  const alert = mistakes.form && <FormAlert>{mistakes.form}</FormAlert>
  const inTheWay = 'Finish these orders first'

  return (
    <>
      {orders.length > 0 && (
        <section className="space-y-3">
          {/* It takes the place of the form that was just sent, and so the focus. */}
          {refused ? (
            <NewTitle level={2}>{inTheWay}</NewTitle>
          ) : (
            <h2 className="text-lg font-semibold">{inTheWay}</h2>
          )}
          {alert}
          <p>You can delete your account once each of them is finished.</p>
          <ul className="space-y-3">
            {orders.map(({ number, reason }) => (
              <li key={number}>
                <TextLink href={`/account/orders/${number}`}>Order {number}</TextLink>{' '}
                {REASONS[reason]}
              </li>
            ))}
          </ul>
        </section>
      )}
      {children}
      {orders.length === 0 && (
        <section className="space-y-4">
          <h2 className="text-lg font-semibold">Delete it now</h2>
          {alert}
          {confirmWith === 'SIGN_IN_AGAIN' ? (
            <>
              <p>
                First sign in with Google once more, so that we know it is you. It leads you back to
                this page, where you have ten minutes.
              </p>
              <GoogleLink next="/account/delete">Sign in with Google</GoogleLink>
            </>
          ) : (
            <form {...form} className="space-y-4">
              {withPassword && (
                <Field
                  label="Your password"
                  hint="So that we know it is you."
                  error={mistakes.fields.currentPassword}
                >
                  {(field) => (
                    <PasswordInput
                      {...field}
                      name="currentPassword"
                      autoComplete="current-password"
                      required
                    />
                  )}
                </Field>
              )}
              <Button type="submit" kind="destructive" pending={pending}>
                Delete my account
              </Button>
            </form>
          )}
        </section>
      )}
      <ConfirmDialog
        open={answer !== undefined}
        title="Delete your account for good?"
        confirm="Yes, delete it"
        onConfirm={() => answered(true)}
        onClose={() => answered(false)}
      >
        The account of <span className="break-words">{email}</span> is deleted at once, and nobody
        can bring it back.
      </ConfirmDialog>
    </>
  )
}
