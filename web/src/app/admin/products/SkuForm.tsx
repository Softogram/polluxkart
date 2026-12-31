'use client'

import { Plus } from 'lucide-react'
import type { Route } from 'next'
import { useRouter } from 'next/navigation'
import { useRef, useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Checkbox, Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { SpecField } from '@/lib/category'
import { AMOUNT, amountOf, formatPaise, paiseOf } from '@/lib/format'
import type { Product, Sku } from '@/lib/product'

const FIELDS = ['code', 'mrpPaise', 'pricePaise', 'weightGrams', 'active']

interface Props {
  product: Product
  /** The one to change. Without it, the form adds a new one. */
  sku?: Sku
  /** The specifications that make versions. */
  fields: SpecField[]
  /** It stands below the list of versions, which it adds to, and stays for the next one (step 2 of a draft). */
  inList?: boolean
}

/** The list of versions, which is step 2 of a draft. */
export const versionsOf = (product: Product): Route =>
  (product.status === 'DRAFT'
    ? `/admin/products/${product.id}/versions`
    : `/admin/products/${product.id}`) as Route

export function SkuForm({ product, sku, fields, inList = false }: Props) {
  const router = useRouter()
  const element = useRef<HTMLFormElement>(null)
  const [news, setNews] = useState('')
  const [leaving, startLeaving] = useTransition()
  const [question, setQuestion] = useState<{ price: number; answer: (yes: boolean) => void }>()

  // Shoppers see another price at once, and one zero too few is quickly typed.
  const isMeant = (price: number) =>
    product.status !== 'PUBLISHED' || !sku || price === sku.pricePaise
      ? true
      : new Promise<boolean>((resolve) => setQuestion({ price, answer: resolve }))
  const answered = (yes: boolean) => {
    question?.answer(yes)
    setQuestion(undefined)
  }

  const names = [...fields.map(({ id }) => id), ...FIELDS]
  const { form, mistakes, pending } = useForm(names, async (values) => {
    const body = {
      code: values.code!,
      mrpPaise: paiseOf(values.mrpPaise!),
      pricePaise: paiseOf(values.pricePaise!),
      weightGrams: values.weightGrams ? Number(values.weightGrams) : null,
      // The browser sends a box only when it is ticked.
      active: 'active' in values,
      options: Object.fromEntries(fields.map(({ id }) => [id, values[id]!])),
    }
    if (!(await isMeant(body.pricePaise))) return

    const query = { version: product.version }
    await unwrap(
      sku
        ? browserApi.PUT('/api/v1/admin/catalog/products/{id}/skus/{sku}', {
            params: { path: { id: product.id, sku: sku.id }, query },
            body,
          })
        : browserApi.POST('/api/v1/admin/catalog/products/{id}/skus', {
            params: { path: { id: product.id }, query },
            body,
          }),
    )
    if (inList) {
      element.current?.reset()
      setNews(`${body.code} is added. Add the next one, or go on.`)
      startLeaving(() => router.refresh())
    } else {
      startLeaving(() => router.push(versionsOf(product)))
    }
  })
  const wrong = mistakes.fields

  return (
    <form
      {...form}
      ref={element}
      className={inList ? 'grid gap-4 sm:grid-cols-2' : 'max-w-xl space-y-4'}
    >
      {mistakes.form && (
        <div className="sm:col-span-2">
          <FormAlert>{mistakes.form}</FormAlert>
        </div>
      )}
      {fields.map(({ id, label, choices }) => (
        <Field key={id} label={label} error={wrong[id]}>
          {(field) => (
            <Select {...field} name={id} required defaultValue={sku?.options[id] ?? ''}>
              <option value="">Please choose</option>
              {choices.map((choice) => (
                <option key={choice}>{choice}</option>
              ))}
            </Select>
          )}
        </Field>
      ))}
      <Field
        label="Code"
        hint="Your own number for it, such as A56-BLACK-128. It stands on invoices and in lists of stock."
        error={wrong.code}
      >
        {(field) => (
          <Input
            {...field}
            name="code"
            required
            autoCapitalize="characters"
            pattern="[ ]*[A-Za-z0-9]+([\-_.\/][A-Za-z0-9]+)*[ ]*"
            defaultValue={sku?.code}
          />
        )}
      </Field>
      <Field
        label="MRP in rupees"
        hint="The price that is printed on the box. Nobody may sell above it."
        error={wrong.mrpPaise}
      >
        {(field) => (
          <Input
            {...field}
            name="mrpPaise"
            required
            inputMode="decimal"
            pattern={AMOUNT}
            defaultValue={sku && amountOf(sku.mrpPaise)}
          />
        )}
      </Field>
      <Field
        label="Price in rupees"
        hint="What the shopper pays, with GST."
        error={wrong.pricePaise}
      >
        {(field) => (
          <Input
            {...field}
            name="pricePaise"
            required
            inputMode="decimal"
            pattern={AMOUNT}
            defaultValue={sku && amountOf(sku.pricePaise)}
          />
        )}
      </Field>
      <Field
        label="Weight in grams (optional)"
        hint="With the packaging. The courier asks for it."
        error={wrong.weightGrams}
      >
        {(field) => (
          <Input
            {...field}
            name="weightGrams"
            inputMode="numeric"
            pattern="[0-9]{1,6}"
            defaultValue={sku?.weightGrams ?? ''}
          />
        )}
      </Field>
      <div className="sm:col-span-2">
        <Checkbox
          name="active"
          defaultChecked={sku?.active ?? true}
          label="Sell this version, as long as it is in stock"
        />
      </div>
      {inList ? (
        <div className="flex flex-wrap items-center gap-4 sm:col-span-2">
          <Button type="submit" kind="outline" size="phoneWide" pending={pending || leaving}>
            <Plus aria-hidden />
            Add this version
          </Button>
          <p role="status" className="text-sm">
            {news}
          </p>
        </div>
      ) : (
        <Button type="submit" pending={pending || leaving}>
          {sku ? 'Save' : 'Add the version'}
        </Button>
      )}
      <ConfirmDialog
        open={question !== undefined}
        title="Change the price?"
        confirm="Change the price"
        onConfirm={() => answered(true)}
        onClose={() => answered(false)}
      >
        {question && sku && (
          <>
            From {formatPaise(sku.pricePaise)} to {formatPaise(question.price)}. Shoppers see it at
            once.
          </>
        )}
      </ConfirmDialog>
    </form>
  )
}
