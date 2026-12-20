'use client'

import { useRouter } from 'next/navigation'
import { useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { DeleteButton } from '../DeleteButton'

export type Brand = components['schemas']['BrandAdminView']

const FIELDS = ['name'] as const

/** Without a brand, it adds a new one. */
export function BrandForm({ brand }: { brand?: Brand }) {
  const router = useRouter()
  const [leaving, startLeaving] = useTransition()
  const { form, mistakes, pending } = useForm(FIELDS, async (body) => {
    await unwrap(
      brand
        ? browserApi.PUT('/api/v1/admin/catalog/brands/{id}', {
            params: { path: { id: brand.id }, query: { version: brand.version } },
            body,
          })
        : browserApi.POST('/api/v1/admin/catalog/brands', { body }),
    )
    startLeaving(() => router.push('/admin/brands'))
  })

  return (
    <form {...form} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Name"
        hint={
          brand
            ? `Its web address stays /brands/${brand.slug}, even when you change the name.`
            : 'As the brand writes it, such as OnePlus. Its web address is made from the name, and stays when you change the name later.'
        }
        error={mistakes.fields.name}
      >
        {(field) => <Input {...field} name="name" required defaultValue={brand?.name} />}
      </Field>
      <Button type="submit" pending={pending || leaving}>
        {brand ? 'Save' : 'Add the brand'}
      </Button>
    </form>
  )
}

export function DeleteBrand({ brand: { id, name } }: { brand: Brand }) {
  const remove = () =>
    unwrap(browserApi.DELETE('/api/v1/admin/catalog/brands/{id}', { params: { path: { id } } }))
  return (
    <DeleteButton what="brand" remove={remove} list="/admin/brands">
      {name} will be gone, and links to it will stop working.
    </DeleteButton>
  )
}
