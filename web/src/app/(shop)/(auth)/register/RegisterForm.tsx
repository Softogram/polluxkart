'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Checkbox, Field, FormAlert, Input } from '@/components/ui/Field'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { AgreeToTerms } from '../AgreeToTerms'
import { ContinueWithGoogle } from '../ContinueWithGoogle'
import { LookIntoYourInbox } from '../LookIntoYourInbox'

interface Account {
  email: string
  password: string
  /** Only when they ticked the box, which is empty when the page opens. */
  marketingEmails: boolean
}

/** They pressed the button under the sentence that says what it means, which is the agreement. */
const ask = (account: Account) =>
  unwrap(browserApi.POST('/api/v1/auth/register', { body: { ...account, acceptsTerms: true } }))

const OFFERS = 'marketingEmails'

export function RegisterForm() {
  const [asked, setAsked] = useState<Account | null>(null)
  const { form, mistakes, pending } = useForm(['email', 'password'], async (values) => {
    // A box that is not ticked is not in the form's values at all.
    const account = {
      email: values.email,
      password: values.password,
      marketingEmails: OFFERS in values,
    }
    await ask(account)
    setAsked(account)
  })

  if (asked) {
    return (
      <LookIntoYourInbox onAgain={() => ask(asked)} onBack={() => setAsked(null)}>
        We sent an email to <strong className="break-words">{asked.email}</strong>. Open the link in
        it to finish. The link works for 24 hours.
      </LookIntoYourInbox>
    )
  }
  return (
    <>
      <h1 className="text-2xl font-bold">Create your account</h1>
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <ContinueWithGoogle next="/" />
      <form {...form} className="space-y-4">
        <Field
          label="Email address"
          hint="You sign in with it, and we write to it about your orders."
          error={mistakes.fields.email}
        >
          {(field) => (
            <Input {...field} name="email" type="email" autoComplete="username" required />
          )}
        </Field>
        <Field label="Password" hint="At least 8 characters." error={mistakes.fields.password}>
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
        <div className="space-y-1">
          <Checkbox
            name={OFFERS}
            value="yes"
            label="Send me offers and news by email"
            aria-describedby="offers-hint"
          />
          <p id="offers-hint" className="text-sm text-muted-foreground">
            You can stop them at any time on your account page.
          </p>
        </div>
        <AgreeToTerms by="creating an account" />
        <Button type="submit" pending={pending}>
          Create account
        </Button>
      </form>
      <p className="text-sm">
        Do you have an account already? <TextLink href="/login">Sign in</TextLink>
      </p>
    </>
  )
}
