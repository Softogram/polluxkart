'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Checkbox, Field, FormAlert, Input, Select, Textarea } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { KINDS, type SpecField, type SpecKind } from '@/lib/category'

const FIELDS = [
  'label',
  'group',
  'kind',
  'unit',
  'choices',
  'filterable',
  'comparable',
  'variant',
] as const

interface Props {
  /** The id of the category. */
  category: string
  /** The one to change. Without it, the form adds a new one. */
  field?: SpecField
  /** The headings that the category has already. */
  groups: string[]
}

export function SpecFieldForm({ category, field, groups }: Props) {
  const router = useRouter()
  const [kind, setKind] = useState<SpecKind>(field?.kind ?? 'CHOICE')
  const [leaving, startLeaving] = useTransition()
  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    const body = {
      kind,
      label: values.label,
      group: values.group,
      unit: kind === 'NUMBER' ? values.unit : null,
      choices: kind === 'CHOICE' ? values.choices.split('\n') : [],
      // The browser sends a box only when it is ticked.
      filterable: 'filterable' in values,
      comparable: 'comparable' in values,
      variant: 'variant' in values,
    }
    await unwrap(
      field
        ? browserApi.PUT('/api/v1/admin/catalog/categories/{id}/fields/{field}', {
            params: {
              path: { id: category, field: field.id },
              query: { version: field.version },
            },
            body,
          })
        : browserApi.POST('/api/v1/admin/catalog/categories/{id}/fields', {
            params: { path: { id: category } },
            body,
          }),
    )
    startLeaving(() => router.push(`/admin/categories/${category}`))
  })
  const wrong = mistakes.fields

  return (
    <form {...form} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field label="Name" hint="Such as Battery." error={wrong.label}>
        {(control) => <Input {...control} name="label" required defaultValue={field?.label} />}
      </Field>
      <Field
        label="Heading"
        hint="Specifications with the same heading stand together, such as Display."
        error={wrong.group}
      >
        {(control) => (
          <>
            <Input {...control} name="group" required list="headings" defaultValue={field?.group} />
            <datalist id="headings">
              {groups.map((group) => (
                <option key={group} value={group} />
              ))}
            </datalist>
          </>
        )}
      </Field>
      <Field
        label="What it is"
        hint={field && 'This stays, because the products have values of this kind.'}
        error={wrong.kind}
      >
        {(control) => (
          <Select
            {...control}
            name="kind"
            value={kind}
            disabled={field !== undefined}
            onChange={(event) => setKind(event.target.value as SpecKind)}
          >
            {Object.entries(KINDS).map(([value, text]) => (
              <option key={value} value={value}>
                {text}
              </option>
            ))}
          </Select>
        )}
      </Field>
      {kind === 'NUMBER' && (
        <Field label="Unit (optional)" hint="Such as inches, GB or mAh." error={wrong.unit}>
          {(control) => <Input {...control} name="unit" defaultValue={field?.unit ?? ''} />}
        </Field>
      )}
      {kind === 'CHOICE' && (
        <Field
          label="The list"
          hint="One on each line, in the order that shoppers see."
          error={wrong.choices}
        >
          {(control) => (
            <Textarea
              {...control}
              name="choices"
              required
              rows={6}
              defaultValue={field?.choices.join('\n')}
            />
          )}
        </Field>
      )}
      <fieldset>
        <legend className="text-sm font-medium">What shoppers can do with it</legend>
        {kind !== 'TEXT' && (
          <Checkbox
            name="filterable"
            defaultChecked={field?.filterable}
            label="Filter products by it"
          />
        )}
        <Checkbox
          name="comparable"
          defaultChecked={field?.comparable}
          label="Compare products by it"
        />
        {kind === 'CHOICE' && (
          <Checkbox
            name="variant"
            defaultChecked={field?.variant}
            label="Choose a version by it. Each one has its own price and stock."
          />
        )}
      </fieldset>
      <Button type="submit" pending={pending || leaving}>
        {field ? 'Save' : 'Add the specification'}
      </Button>
    </form>
  )
}
