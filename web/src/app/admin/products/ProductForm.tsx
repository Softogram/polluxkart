'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition, type ReactNode } from 'react'
import { Description } from '@/components/product/Description'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Select, Textarea } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { bpsOf, percentOf, type Category } from '@/lib/category'
import { withPath, type Product } from '@/lib/product'
import { Box } from '../Look'
import { StepEnd, useAfterSave } from './StepEnd'
import type { Step } from './steps'

const FIELDS = [
  'name',
  'category',
  'brand',
  'modelNumber',
  'description',
  'warrantyMonths',
  'hsnCode',
  'gstRateBps',
  'countryOfOrigin',
  'maker',
  'pieces',
] as const

interface Props {
  /** The one to change. Without it, the form adds a new one. */
  product?: Product
  categories: Category[]
  brands: components['schemas']['BrandAdminView'][]
  countries: { code: string; name: string }[]
  /** For a draft, and a product that is being added: the first of its five steps. */
  step?: Step
}

/**
 * What a product is, in two boxes: what it is, and what the law asks for. Beside them on a laptop, below the
 * description on a phone, what shoppers will see of the description.
 */
export function ProductForm({ product, categories, brands, countries, step }: Props) {
  const router = useRouter()
  const { choose, addressFor } = useAfterSave(step)
  const [category, setCategory] = useState(product?.category ?? '')
  const [description, setDescription] = useState(product?.description ?? '')
  const [leaving, startLeaving] = useTransition()
  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    const body = {
      ...values,
      warrantyMonths: values.warrantyMonths ? Number(values.warrantyMonths) : null,
      gstRateBps: bpsOf(values.gstRateBps),
      pieces: Number(values.pieces),
    }
    let id = product?.id
    if (product) {
      await unwrap(
        browserApi.PUT('/api/v1/admin/catalog/products/{id}', {
          params: { path: { id: product.id }, query: { version: product.version } },
          body,
        }),
      )
    } else {
      id = (await unwrap(browserApi.POST('/api/v1/admin/catalog/products', { body }))).id
    }
    startLeaving(() => router.push(addressFor(id!)))
  })
  const wrong = mistakes.fields
  // A new product begins with the tax of its category.
  const tax = product ?? categories.find(({ id }) => id === category)

  return (
    <form {...form} className="space-y-6">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      {/* One grid, so that the preview stands below the description on a phone and beside both boxes on a laptop. */}
      <div className="grid gap-6 lg:grid-cols-3 lg:items-start">
        <div className="lg:col-span-2">
          <Box title="What it is">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Category" error={wrong.category}>
                {(field) => (
                  <Select
                    {...field}
                    name="category"
                    required
                    value={category}
                    onChange={(event) => setCategory(event.target.value)}
                  >
                    <option value="">Please choose</option>
                    {withPath(categories).map(({ id, path }) => (
                      <option key={id} value={id}>
                        {path}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>
              <Field label="Brand" error={wrong.brand}>
                {(field) => (
                  <Select {...field} name="brand" required defaultValue={product?.brand ?? ''}>
                    <option value="">Please choose</option>
                    {brands.map(({ id, name }) => (
                      <option key={id} value={id}>
                        {name}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>
            </div>
            <p className="rounded-md bg-secondary px-3 py-2 text-sm text-secondary-foreground">
              The category brings the HSN code, the GST rate and the list of specifications.
            </p>
            <Field
              label="Name"
              hint={
                product
                  ? `Its web address stays /p/${product.slug}, even when you change the name.`
                  : 'Without the brand, such as Galaxy A56. The web address is made from both, and stays when you change the name later.'
              }
              error={wrong.name}
            >
              {(field) => <Input {...field} name="name" required defaultValue={product?.name} />}
            </Field>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field
                label="Model number (optional)"
                hint="As it stands on the box, such as SM-A566B."
                error={wrong.modelNumber}
              >
                {(field) => (
                  <Input {...field} name="modelNumber" defaultValue={product?.modelNumber ?? ''} />
                )}
              </Field>
              <Field
                label="Warranty in months (optional)"
                hint="Leave it empty when there is none."
                error={wrong.warrantyMonths}
              >
                {(field) => (
                  <Input
                    {...field}
                    name="warrantyMonths"
                    inputMode="numeric"
                    pattern="[0-9]{1,3}"
                    defaultValue={product?.warrantyMonths ?? ''}
                  />
                )}
              </Field>
            </div>
            <Field
              label="Description (optional)"
              hint="An empty line begins a new paragraph. A line that begins with - is an entry of a list, and one that begins with # is a heading. Two stars on each side make words **bold**."
              error={wrong.description}
            >
              {(field) => (
                <Textarea
                  {...field}
                  name="description"
                  rows={10}
                  maxLength={10_000}
                  value={description}
                  onChange={(event) => setDescription(event.target.value)}
                />
              )}
            </Field>
          </Box>
        </div>
        <div className="rounded-xl border border-border bg-card p-5 lg:sticky lg:top-6 lg:col-start-3 lg:row-span-2 lg:row-start-1">
          <Preview>{description.trim() && <Description text={description} />}</Preview>
        </div>
        <div className="lg:col-span-2">
          <Box title="What the law asks for">
            <p className="text-sm">Needed before shoppers can see it.</p>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field
                label="Country where it was made"
                hint="As it stands on the box."
                error={wrong.countryOfOrigin}
              >
                {(field) => (
                  <Select
                    {...field}
                    name="countryOfOrigin"
                    defaultValue={product?.countryOfOrigin ?? ''}
                  >
                    <option value="">Please choose</option>
                    {countries.map(({ code, name }) => (
                      <option key={code} value={code}>
                        {name}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>
              <Field
                label="Pieces in the box"
                hint="How many of it a shopper gets, such as 2 for a pair of cables."
                error={wrong.pieces}
              >
                {(field) => (
                  <Input
                    {...field}
                    name="pieces"
                    required
                    inputMode="numeric"
                    pattern="[0-9]{1,4}"
                    defaultValue={product?.pieces ?? 1}
                  />
                )}
              </Field>
            </div>
            <Field
              label="Manufacturer or importer"
              hint="Name and address, as they stand on the box."
              error={wrong.maker}
            >
              {(field) => (
                <Textarea {...field} name="maker" rows={2} defaultValue={product?.maker ?? ''} />
              )}
            </Field>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field
                label="HSN code"
                hint="The number of GST for this kind of product, with 4, 6 or 8 digits."
                error={wrong.hsnCode}
              >
                {(field) => (
                  <Input
                    {...field}
                    key={product ? '' : category}
                    name="hsnCode"
                    inputMode="numeric"
                    defaultValue={tax?.hsnCode ?? ''}
                  />
                )}
              </Field>
              <Field
                label="GST rate in percent"
                hint="Such as 18. Please ask your chartered accountant."
                error={wrong.gstRateBps}
              >
                {(field) => (
                  <Input
                    {...field}
                    key={product ? '' : category}
                    name="gstRateBps"
                    inputMode="decimal"
                    pattern="[0-9]{1,2}([.][0-9]{1,2})?"
                    defaultValue={percentOf(tax?.gstRateBps ?? null)}
                  />
                )}
              </Field>
            </div>
          </Box>
        </div>
      </div>
      {step === undefined ? (
        <Button type="submit" size="phoneWide" pending={pending || leaving}>
          {product ? 'Save' : 'Add the product'}
        </Button>
      ) : (
        <StepEnd step={step} pending={pending || leaving} choose={choose} />
      )}
    </form>
  )
}

/** The description as shoppers will read it, while it is typed. */
function Preview({ children }: { children: ReactNode }) {
  return (
    <section aria-label="What shoppers will see" className="space-y-3">
      <h2 className="font-heading text-base font-semibold">What shoppers will see</h2>
      {children || (
        <p className="text-sm text-muted-foreground">The description shows here as you type it.</p>
      )}
    </section>
  )
}
