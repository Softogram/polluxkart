'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { STATES } from '@/lib/address'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { TaxSettings } from '@/lib/tax-settings'
import { ClosePart } from './Part'

const FIELDS = [
  'legalName',
  'gstin',
  'state',
  'addressLine1',
  'addressLine2',
  'city',
  'pincode',
  'invoicePrefix',
] as const

/**
 * Changes what an invoice says about the shop. It sends the version that the page showed, so that an admin never
 * undoes what another one saved a moment before.
 */
export function DetailsForm({ settings }: { settings: TaxSettings }) {
  const router = useRouter()
  const [news, setNews] = useState('')
  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    setNews('')
    await unwrap(
      browserApi.PUT('/api/v1/admin/invoices/settings', {
        params: { query: { version: settings.version } },
        body: { ...values, state: values.state as TaxSettings['state'] },
      }),
    )
    setNews('Saved.')
    router.refresh()
  })
  const wrong = mistakes.fields

  return (
    // A new form when somebody saved, so that it shows the details as the shop keeps them.
    <form {...form} key={settings.version} className="space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Legal name"
        hint="The name on the GST certificate, which may differ from the name of the shop."
        error={wrong.legalName}
      >
        {(field) => (
          <Input
            {...field}
            name="legalName"
            required
            maxLength={100}
            defaultValue={settings.legalName ?? ''}
          />
        )}
      </Field>
      <Field
        label="GSTIN"
        hint="The shop's GST registration number: 15 letters and digits."
        error={wrong.gstin}
      >
        {(field) => (
          <Input
            {...field}
            name="gstin"
            required
            // The API puts small letters and spaces right.
            pattern="\s*(?:[0-9A-Za-z]\s*){15}"
            autoCapitalize="characters"
            autoComplete="off"
            spellCheck={false}
            defaultValue={settings.gstin ?? ''}
          />
        )}
      </Field>
      <Field
        label="State where the shop is registered"
        hint="It decides the tax of every new order: CGST and SGST inside this state, IGST to every other one. Orders that were placed keep their tax."
        error={wrong.state}
      >
        {(field) => (
          <Select {...field} name="state" required defaultValue={settings.state}>
            {Object.entries(STATES).map(([state, name]) => (
              <option key={state} value={state}>
                {name}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field label="Registered address, first line" error={wrong.addressLine1}>
        {(field) => (
          <Input
            {...field}
            name="addressLine1"
            required
            maxLength={100}
            defaultValue={settings.addressLine1 ?? ''}
          />
        )}
      </Field>
      <Field label="Second line (optional)" error={wrong.addressLine2}>
        {(field) => (
          <Input
            {...field}
            name="addressLine2"
            maxLength={100}
            defaultValue={settings.addressLine2 ?? ''}
          />
        )}
      </Field>
      <Field label="Town or city" error={wrong.city}>
        {(field) => (
          <Input
            {...field}
            name="city"
            required
            maxLength={50}
            defaultValue={settings.city ?? ''}
          />
        )}
      </Field>
      <Field label="Pincode" hint="6 digits." error={wrong.pincode}>
        {(field) => (
          <Input
            {...field}
            name="pincode"
            required
            inputMode="numeric"
            pattern="\s*[1-9][0-9]{2}\s?[0-9]{3}\s*"
            defaultValue={settings.pincode ?? ''}
          />
        )}
      </Field>
      <Field
        label="Invoice prefix"
        hint="What every invoice number begins with, such as AB in AB/26-27/000123. 1 to 3 letters or digits, but not CN, which is for credit notes. It stays for the whole financial year once an invoice has it."
        error={wrong.invoicePrefix}
      >
        {(field) => (
          <div className="max-w-40">
            <Input
              {...field}
              name="invoicePrefix"
              required
              pattern="\s*[0-9A-Za-z]{1,3}\s*"
              autoCapitalize="characters"
              autoComplete="off"
              spellCheck={false}
              defaultValue={settings.invoicePrefix ?? ''}
            />
          </div>
        )}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" pending={pending}>
          Save the details
        </Button>
        <ClosePart />
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </form>
  )
}
