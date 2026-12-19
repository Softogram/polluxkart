'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { NewTitle } from '@/components/ui/NewTitle'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'

interface Account {
  email: string
  password: string
}

const ask = (account: Account) =>
  unwrap(browserApi.POST('/api/v1/auth/register', { body: account }))

export function RegisterForm() {
  const [asked, setAsked] = useState<Account | null>(null)
  const { form, mistakes, pending } = useForm(['email', 'password'], async (account) => {
    await ask(account)
    setAsked(account)
  })

  if (asked) return <LookIntoYourInbox account={asked} onBack={() => setAsked(null)} />
  return (
    <>
      <h1 className="text-2xl font-bold">Create your account</h1>
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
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

/** It says the same whether the address has an account or not. Only the email tells. */
function LookIntoYourInbox({ account, onBack }: { account: Account; onBack: () => void }) {
  const [news, setNews] = useState('')
  const [pending, setPending] = useState(false)

  async function sendAgain() {
    setPending(true)
    setNews(await ask(account).then(() => 'We sent you another email.', explain))
    setPending(false)
  }

  return (
    <>
      <NewTitle>Look into your inbox</NewTitle>
      <p>
        We sent an email to <strong className="break-words">{account.email}</strong>. Open the link
        in it to finish. The link works for 24 hours.
      </p>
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
