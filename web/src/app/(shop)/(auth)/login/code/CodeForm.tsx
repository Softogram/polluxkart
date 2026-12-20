'use client'

import type { Route } from 'next'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { openAnew } from '@/lib/open-anew'

/** Opens the rest of the shop to an admin, and then the page that they wanted. */
export function CodeForm({ next }: { next: Route }) {
  const { form, mistakes, pending } = useForm(['code'], async ({ code }) => {
    // Many apps show the digits in two groups, and people type them like that.
    const body = { code: code.replace(/\s/g, '') }
    await unwrap(browserApi.POST('/api/v1/auth/code', { body }))
    await openAnew(next)
  })

  return (
    <form {...form} className="space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field label="Code from your app" error={mistakes.fields.code}>
        {(field) => (
          <Input {...field} name="code" inputMode="numeric" autoComplete="one-time-code" required />
        )}
      </Field>
      <Button type="submit" pending={pending}>
        Go on
      </Button>
    </form>
  )
}
