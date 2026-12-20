'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { bpsOf, percentOf, type Category } from '@/lib/category'

const FIELDS = ['name', 'parent', 'hsnCode', 'gstRateBps'] as const

interface Props {
  /** The one to change. Without it, the form adds a new one. */
  category?: Category
  /** Those that this one can stand in. */
  parents: Category[]
}

export function CategoryForm({ category, parents }: Props) {
  const router = useRouter()
  const [saved, setSaved] = useState(false)
  const [moving, startMoving] = useTransition()
  const { form, mistakes, pending } = useForm(
    FIELDS,
    async ({ name, parent, hsnCode, gstRateBps }) => {
      setSaved(false)
      const body = { name, parent: parent || null, hsnCode, gstRateBps: bpsOf(gstRateBps) }
      if (category) {
        await unwrap(
          browserApi.PUT('/api/v1/admin/catalog/categories/{id}', {
            params: { path: { id: category.id }, query: { version: category.version } },
            body,
          }),
        )
        setSaved(true)
        startMoving(() => router.refresh())
      } else {
        const { id } = await unwrap(browserApi.POST('/api/v1/admin/catalog/categories', { body }))
        startMoving(() => router.push(`/admin/categories/${id}`))
      }
    },
  )
  const wrong = mistakes.fields

  return (
    <form {...form} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Name"
        hint={
          category
            ? `Its web address stays /c/${category.slug}, even when you change the name.`
            : 'Its web address is made from the name, and stays when you change the name later.'
        }
        error={wrong.name}
      >
        {(field) => <Input {...field} name="name" required defaultValue={category?.name} />}
      </Field>
      <Field label="Inside another category (optional)" error={wrong.parent}>
        {(field) => (
          <Select {...field} name="parent" defaultValue={category?.parent ?? ''}>
            <option value="">No, it stands by itself</option>
            {parents.map(({ id, name }) => (
              <option key={id} value={id}>
                {name}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field
        label="HSN code (optional)"
        hint="The code that GST uses for this kind of product, with 4, 6 or 8 digits. New products start with it."
        error={wrong.hsnCode}
      >
        {(field) => (
          <Input
            {...field}
            name="hsnCode"
            inputMode="numeric"
            defaultValue={category?.hsnCode ?? ''}
          />
        )}
      </Field>
      <Field
        label="GST rate in percent (optional)"
        hint="Such as 18. New products start with it. Please ask your chartered accountant."
        error={wrong.gstRateBps}
      >
        {(field) => (
          <Input
            {...field}
            name="gstRateBps"
            inputMode="decimal"
            pattern="[0-9]{1,2}([.][0-9]{1,2})?"
            defaultValue={percentOf(category?.gstRateBps ?? null)}
          />
        )}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" pending={pending || moving}>
          {category ? 'Save' : 'Add the category'}
        </Button>
        <p role="status" className="text-sm">
          {saved && 'Saved.'}
        </p>
      </div>
    </form>
  )
}
