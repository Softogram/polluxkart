'use client'

import type { Route } from 'next'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { openAnew } from '@/lib/open-anew'
import { ContinueWithGoogle } from '../ContinueWithGoogle'

interface Props {
  /** The page to go on to. */
  next: Route
  /** Why signing in with Google did not work. */
  problem?: string
}

export function LoginForm({ next, problem }: Props) {
  const { form, mistakes, pending } = useForm(['email', 'password'], async (credentials) => {
    await unwrap(browserApi.POST('/api/v1/auth/login', { body: credentials }))
    await openAnew(next)
  })

  const alert = mistakes.form ?? problem

  return (
    <>
      <h1 className="text-2xl font-bold">Sign in</h1>
      {alert && <FormAlert>{alert}</FormAlert>}
      <ContinueWithGoogle next={next} />
      <form {...form} className="space-y-4">
        <Field label="Email address" error={mistakes.fields.email}>
          {(field) => (
            <Input {...field} name="email" type="email" autoComplete="username" required />
          )}
        </Field>
        <Field label="Password" error={mistakes.fields.password}>
          {(field) => (
            <PasswordInput {...field} name="password" autoComplete="current-password" required />
          )}
        </Field>
        <Button type="submit" pending={pending}>
          Sign in
        </Button>
      </form>
      <p className="text-sm">
        <TextLink href="/forgot-password">Forgot your password?</TextLink>
      </p>
      <p className="text-sm">
        Are you new here? <TextLink href="/register">Create your account</TextLink>
      </p>
    </>
  )
}
