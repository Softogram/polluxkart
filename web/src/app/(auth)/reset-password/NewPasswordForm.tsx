'use client'

import Link from 'next/link'
import { useState } from 'react'
import { Button, buttonStyle } from '@/components/ui/Button'
import { Field, FormAlert } from '@/components/ui/Field'
import { NewTitle } from '@/components/ui/NewTitle'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { useSecretOfTheLink } from '@/lib/secret-of-the-link'

export function NewPasswordForm() {
  const token = useSecretOfTheLink()
  const [done, setDone] = useState(false)
  const { form, mistakes, pending } = useForm(['password'], async ({ password }) => {
    await unwrap(
      browserApi.POST('/api/v1/auth/password-reset/confirm', {
        body: { token: token ?? '', password },
      }),
    )
    setDone(true)
  })

  if (done) {
    return (
      <>
        <NewTitle>Your password is changed</NewTitle>
        <p>To be safe, we signed you out on every device. Sign in with your new password.</p>
        <Link href="/login" className={buttonStyle()}>
          Sign in
        </Link>
      </>
    )
  }
  return (
    <>
      <h1 className="text-2xl font-bold">Choose a new password</h1>
      {token === '' ? (
        <FormAlert>
          This address is not complete. Please open the link in our email once more.
        </FormAlert>
      ) : (
        <>
          {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
          <form {...form} className="space-y-4">
            <Field
              label="New password"
              hint="At least 8 characters."
              error={mistakes.fields.password}
            >
              {(field) => (
                <PasswordInput
                  {...field}
                  name="password"
                  autoComplete="new-password"
                  minLength={8}
                  required
                />
              )}
            </Field>
            <Button type="submit" pending={pending}>
              Change my password
            </Button>
          </form>
        </>
      )}
      <p className="text-sm">
        Is the link too old? <TextLink href="/forgot-password">Ask for another one</TextLink>.
      </p>
    </>
  )
}
