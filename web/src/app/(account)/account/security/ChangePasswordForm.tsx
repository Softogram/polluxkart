'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert } from '@/components/ui/Field'
import { PasswordInput } from '@/components/ui/PasswordInput'
import { TextLink } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'

export function ChangePasswordForm() {
  const router = useRouter()
  const [times, setTimes] = useState(0)
  const { form, mistakes, pending } = useForm(['currentPassword', 'password'], async (body) => {
    await unwrap(browserApi.POST('/api/v1/me/password', { body }))
    setTimes(times + 1)
    // The list of devices is shorter now.
    router.refresh()
  })

  const wrong = mistakes.form !== null || Object.keys(mistakes.fields).length > 0

  return (
    <section className="space-y-4">
      <h2 className="text-lg font-semibold">Change your password</h2>
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      {/* With another key, React makes new and empty fields. */}
      <form {...form} key={times} className="space-y-4">
        <Field label="Current password" error={mistakes.fields.currentPassword}>
          {(field) => (
            <PasswordInput
              {...field}
              name="currentPassword"
              autoComplete="current-password"
              required
            />
          )}
        </Field>
        <Field label="New password" hint="At least 8 characters." error={mistakes.fields.password}>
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
          Change password
        </Button>
      </form>
      <p role="status" className="text-sm">
        {times > 0 && !wrong && 'Your password is changed. All other devices are signed out.'}
      </p>
      <p className="text-sm">
        Forgot your current password?{' '}
        <TextLink href="/forgot-password">Get a link by email</TextLink>
      </p>
    </section>
  )
}
