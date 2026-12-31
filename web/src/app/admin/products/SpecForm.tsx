'use client'

import { useRouter } from 'next/navigation'
import { useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { SpecField } from '@/lib/category'
import type { Product, SpecValue } from '@/lib/product'
import { Box } from '../Look'
import { StepEnd, useAfterSave } from './StepEnd'
import type { Step } from './steps'

interface Props {
  product: Product
  /** Those that are about the whole product, and not about one version. */
  fields: SpecField[]
  /** For a draft: step 4 of 5. */
  step?: Step
}

/** The fields under each heading, such as "Display", in the order of the category. */
export function byGroup(fields: SpecField[]): [group: string, fields: SpecField[]][] {
  const groups = new Map<string, SpecField[]>()
  for (const field of fields) groups.set(field.group, [...(groups.get(field.group) ?? []), field])
  return [...groups]
}

/** What is known about a product. An empty field is not known, and shoppers do not see it. */
export function SpecForm({ product, fields, step }: Props) {
  const router = useRouter()
  const { choose, addressFor } = useAfterSave(step)
  const [leaving, startLeaving] = useTransition()
  const names = fields.map(({ id }) => id)
  const { form, mistakes, pending } = useForm(names, async (values) => {
    const items = fields.flatMap(({ id, kind }) => {
      const value = values[id]!.trim()
      return value === '' ? [] : { field: id, ...valueFor(kind, value) }
    })
    await unwrap(
      browserApi.PUT('/api/v1/admin/catalog/products/{id}/specifications', {
        params: { path: { id: product.id }, query: { version: product.version } },
        body: { items },
      }),
    )
    startLeaving(() => router.push(addressFor(product.id)))
  })

  return (
    <form {...form} className="space-y-6">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <div className="grid items-start gap-5 lg:grid-cols-2">
        {byGroup(fields).map(([group, inGroup]) => (
          <Box key={group} title={group}>
            {inGroup.map((field) => (
              <Field
                key={field.id}
                label={field.unit ? `${field.label} in ${field.unit}` : field.label}
                error={mistakes.fields[field.id]}
              >
                {(control) => (
                  <SpecControl
                    {...control}
                    field={field}
                    value={product.specifications.find((known) => known.field === field.id)}
                  />
                )}
              </Field>
            ))}
          </Box>
        ))}
      </div>
      {step === undefined ? (
        <Button type="submit" size="phoneWide" pending={pending || leaving}>
          Save
        </Button>
      ) : (
        <StepEnd step={step} pending={pending || leaving} choose={choose} />
      )}
    </form>
  )
}

function valueFor(kind: SpecField['kind'], value: string) {
  const nothing = { text: null, number: null, yesNo: null }
  if (kind === 'NUMBER') return { ...nothing, number: Number(value) }
  if (kind === 'YES_NO') return { ...nothing, yesNo: value === 'yes' }
  return { ...nothing, text: value }
}

interface ControlProps {
  id: string
  'aria-invalid'?: true
  'aria-describedby'?: string
  field: SpecField
  value?: SpecValue
}

function SpecControl({ field: { id: name, kind, choices }, value, ...control }: ControlProps) {
  if (kind === 'TEXT') {
    return <Input {...control} name={name} maxLength={200} defaultValue={value?.text ?? ''} />
  }
  if (kind === 'NUMBER') {
    return (
      <Input
        {...control}
        name={name}
        inputMode="decimal"
        pattern="[0-9]{1,9}([.][0-9]{1,3})?"
        defaultValue={value?.number ?? ''}
      />
    )
  }
  const known = value?.yesNo == null ? value?.text : value.yesNo ? 'yes' : 'no'
  return (
    <Select {...control} name={name} defaultValue={known ?? ''}>
      <option value="">Not known</option>
      {kind === 'YES_NO' ? (
        <>
          <option value="yes">Yes</option>
          <option value="no">No</option>
        </>
      ) : (
        choices.map((choice) => <option key={choice}>{choice}</option>)
      )}
    </Select>
  )
}
