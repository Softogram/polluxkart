'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { askWhoIsHere } from '@/lib/visitor'

export function NameForm({ name }: { name: string | null }) {
  const router = useRouter()
  const [saved, setSaved] = useState(false)
  const { form, mistakes, pending } = useForm(['name'], async (body) => {
    setSaved(false)
    await unwrap(browserApi.PUT('/api/v1/me/name', { body }))
    setSaved(true)
    router.refresh()
    await askWhoIsHere()
  })

  return (
    <form {...form} className="space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field label="Your name (optional)" error={mistakes.fields.name}>
        {(field) => <Input {...field} name="name" autoComplete="name" defaultValue={name ?? ''} />}
      </Field>
      <Button type="submit" kind="outline" pending={pending}>
        Save your name
      </Button>
      <p role="status" className="text-sm">
        {saved && 'Saved.'}
      </p>
    </form>
  )
}
