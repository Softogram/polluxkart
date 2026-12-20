'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { LookIntoYourInbox } from '../LookIntoYourInbox'

const ask = (email: string) =>
  unwrap(browserApi.POST('/api/v1/auth/password-reset/request', { body: { email } }))

export function ForgotForm() {
  const [asked, setAsked] = useState('')
  const { form, mistakes, pending } = useForm(['email'], async ({ email }) => {
    await ask(email)
    setAsked(email)
  })

  if (asked) {
    return (
      <LookIntoYourInbox onAgain={() => ask(asked)} onBack={() => setAsked('')}>
        If <strong className="break-words">{asked}</strong> has an account, we sent an email to it.
        Open the link in it to choose a new password. The link works for 30 minutes.
      </LookIntoYourInbox>
    )
  }
  return (
    <>
      <h1 className="text-2xl font-bold">Forgot your password?</h1>
      <p>Enter the email address of your account. We send you a link to choose a new password.</p>
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <form {...form} className="space-y-4">
        <Field label="Email address" error={mistakes.fields.email}>
          {(field) => (
            <Input {...field} name="email" type="email" autoComplete="username" required />
          )}
        </Field>
        <Button type="submit" pending={pending}>
          Send me a link
        </Button>
      </form>
      <p className="text-sm">
        Do you remember it? <TextLink href="/login">Sign in</TextLink>
      </p>
    </>
  )
}
