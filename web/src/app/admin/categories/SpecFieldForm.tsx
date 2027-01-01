'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Checkbox, Field, FormAlert, Input, Textarea } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { KINDS, type SpecField, type SpecKind } from '@/lib/category'
import { Box } from '../Look'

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

/**
 * A specification in three questions, with what shoppers will see beside them on a laptop, and below them on a
 * phone, while they are answered.
 */
export function SpecFieldForm({ category, field, groups }: Props) {
  const router = useRouter()
  const [kind, setKind] = useState<SpecKind>(field?.kind ?? 'CHOICE')
  const [seen, setSeen] = useState<Seen>({
    label: field?.label ?? '',
    group: field?.group ?? '',
    unit: field?.unit ?? '',
    choices: field?.choices ?? [],
    filterable: field?.filterable ?? false,
    comparable: field?.comparable ?? false,
    variant: field?.variant ?? false,
  })
  const see = (change: Partial<Seen>) => setSeen((before) => ({ ...before, ...change }))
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
    <form {...form} className="space-y-6">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <div className="grid items-start gap-6 lg:grid-cols-3">
        <div className="space-y-6 lg:col-span-2">
          <Box title="1. What is it called?">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Name" hint="Such as Battery." error={wrong.label}>
                {(control) => (
                  <Input
                    {...control}
                    name="label"
                    required
                    defaultValue={field?.label}
                    onChange={(event) => see({ label: event.target.value })}
                  />
                )}
              </Field>
              <Field
                label="Heading"
                hint="Specifications with the same heading stand together, such as Display."
                error={wrong.group}
              >
                {(control) => (
                  <>
                    <Input
                      {...control}
                      name="group"
                      required
                      list="headings"
                      defaultValue={field?.group}
                      onChange={(event) => see({ group: event.target.value })}
                    />
                    <datalist id="headings">
                      {groups.map((group) => (
                        <option key={group} value={group} />
                      ))}
                    </datalist>
                  </>
                )}
              </Field>
            </div>
          </Box>
          <Box title="2. What do you fill in?">
            <fieldset className="space-y-3" aria-describedby="kind-hint">
              <legend className="sr-only">What you fill in for each product</legend>
              <p id="kind-hint" className="text-sm text-muted-foreground">
                {field
                  ? 'This stays, because the products have values of this kind.'
                  : 'This cannot be changed later.'}
              </p>
              <div className="grid gap-3 sm:grid-cols-2">
                {Object.entries(KINDS).map(([value, text]) => (
                  <label
                    key={value}
                    className="flex min-h-11 cursor-pointer items-center gap-3 rounded-lg border-2 border-border p-3 text-sm has-checked:border-primary-dark has-disabled:cursor-not-allowed"
                  >
                    <input
                      type="radio"
                      name="kind"
                      value={value}
                      checked={kind === value}
                      disabled={field !== undefined}
                      onChange={() => setKind(value as SpecKind)}
                      className="size-4 shrink-0 accent-primary"
                    />
                    {text}
                  </label>
                ))}
              </div>
            </fieldset>
            {kind === 'NUMBER' && (
              <Field label="Unit (optional)" hint="Such as inches, GB or mAh." error={wrong.unit}>
                {(control) => (
                  <Input
                    {...control}
                    name="unit"
                    defaultValue={field?.unit ?? ''}
                    onChange={(event) => see({ unit: event.target.value })}
                  />
                )}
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
                    onChange={(event) => see({ choices: event.target.value.split('\n') })}
                  />
                )}
              </Field>
            )}
          </Box>
          <Box title="3. What can shoppers do with it?">
            <fieldset>
              <legend className="sr-only">What shoppers can do with it</legend>
              {kind !== 'TEXT' && (
                <Checkbox
                  name="filterable"
                  // Gone with another kind and back: as it was, and as the preview says.
                  defaultChecked={seen.filterable}
                  onChange={(event) => see({ filterable: event.target.checked })}
                  label="Filter products by it"
                />
              )}
              <Checkbox
                name="comparable"
                defaultChecked={field?.comparable}
                onChange={(event) => see({ comparable: event.target.checked })}
                label="Compare products by it"
              />
              {kind === 'CHOICE' && (
                <Checkbox
                  name="variant"
                  // Gone with another kind and back: as it was, and as the preview says.
                  defaultChecked={seen.variant}
                  onChange={(event) => see({ variant: event.target.checked })}
                  label="Choose a version by it. Each one has its own price and stock."
                />
              )}
            </fieldset>
          </Box>
        </div>
        <WhatShoppersSee seen={seen} kind={kind} />
      </div>
      <Button type="submit" size="phoneWide" pending={pending || leaving}>
        {field ? 'Save' : 'Add the specification'}
      </Button>
    </form>
  )
}

/** What the form knows so far, for what shoppers will see. */
interface Seen {
  label: string
  group: string
  unit: string
  choices: string[]
  filterable: boolean
  comparable: boolean
  variant: boolean
}

/** In words, and without values that nobody typed: each product gets its own. */
function WhatShoppersSee({ seen, kind }: { seen: Seen; kind: SpecKind }) {
  const name = seen.label.trim() || 'It'
  const choices = seen.choices.map((choice) => choice.trim()).filter(Boolean)
  const filters = seen.filterable && kind !== 'TEXT'
  const value = {
    CHOICE: choices.length > 0 ? `one of ${choices.join(', ')}` : 'one of the list',
    NUMBER: seen.unit.trim() ? `a number in ${seen.unit.trim()}` : 'a number',
    YES_NO: 'Yes or No',
    TEXT: 'the text of each product',
  }[kind]
  return (
    <section
      aria-label="What shoppers will see"
      className="space-y-4 rounded-xl bg-secondary p-5 text-sm text-secondary-foreground lg:sticky lg:top-6"
    >
      <h2 className="font-heading text-lg font-semibold">What shoppers will see</h2>
      <div className="space-y-1">
        <h3 className="font-semibold">On the page of a product</h3>
        <p>{`${name}, under ${seen.group.trim() || 'its heading'}: ${value}.`}</p>
        {seen.variant && kind === 'CHOICE' && <p>{`A choice of versions by ${name}.`}</p>}
      </div>
      <div className="space-y-1">
        <h3 className="font-semibold">In the filters</h3>
        <p>
          {filters
            ? `${name}, to choose ${kind === 'NUMBER' ? 'from and to' : 'from'}.`
            : 'Not there.'}
        </p>
      </div>
      <div className="space-y-1">
        <h3 className="font-semibold">When products are compared</h3>
        <p>{seen.comparable ? `A row of its own: ${name}.` : 'Not there.'}</p>
      </div>
    </section>
  )
}
