'use client'

import Link from 'next/link'
import { useState, useSyncExternalStore } from 'react'
import { Button, buttonStyle } from '@/components/ui/Button'
import { Field, FormAlert } from '@/components/ui/Field'
import { NewTitle } from '@/components/ui/NewTitle'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'

export function ConfirmForm() {
  const token = useSecretOfTheLink()
  const [done, setDone] = useState(false)
  const { form, mistakes, pending } = useForm(['password'], async ({ password }) => {
    await unwrap(
      browserApi.POST('/api/v1/auth/verify-email', { body: { token: token ?? '', password } }),
    )
    setDone(true)
  })

  if (done) {
    return (
      <>
        <NewTitle>Your account is ready</NewTitle>
        <p>You are signed in. Next time, use your email address and your password.</p>
        <Link href="/" className={buttonStyle()}>
          Go to the shop
        </Link>
      </>
    )
  }
  return (
    <>
      <h1 className="text-2xl font-bold">Confirm your email address</h1>
      {token === '' ? (
        <FormAlert>
          This address is not complete. Please open the link in our email once more.
        </FormAlert>
      ) : (
        <>
          {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
          <form {...form} className="space-y-4">
            <Field
              label="Password"
              hint="The one that you chose for your new account."
              error={mistakes.fields.password}
            >
              {(field) => (
                <PasswordInput
                  {...field}
                  name="password"
                  autoComplete="current-password"
                  required
                />
              )}
            </Field>
            <Button type="submit" pending={pending}>
              Confirm my address
            </Button>
          </form>
        </>
      )}
      <p className="text-sm">
        Have you confirmed it already? <TextLink href="/login">Sign in</TextLink>. Is the link too
        old, or did you forget the password?{' '}
        <TextLink href="/register">Create your account again</TextLink>.
      </p>
    </>
  )
}

/**
 * The part of the address after the #. A browser never sends that part anywhere, so the secret is in no
 * log of a server and reaches no other website. It is null while the page is built on the server.
 */
function useSecretOfTheLink(): string | null {
  return useSyncExternalStore(
    onNewLink,
    () => window.location.hash.slice(1),
    () => null,
  )
}

function onNewLink(react: () => void) {
  window.addEventListener('hashchange', react)
  return () => window.removeEventListener('hashchange', react)
}
