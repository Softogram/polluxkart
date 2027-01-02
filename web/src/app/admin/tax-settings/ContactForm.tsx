'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { Contact } from '@/lib/tax-settings'
import { ClosePart } from './Part'

const FIELDS = [
  'supportEmail',
  'supportPhone',
  'grievanceOfficerName',
  'grievanceOfficerDesignation',
] as const

/**
 * Changes how shoppers reach the shop, which every page shows beside the seller (#171). It has a version of its
 * own, so that it never gets into the way of the details.
 */
export function ContactForm({ contact }: { contact: Contact }) {
  const router = useRouter()
  const [news, setNews] = useState('')
  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    setNews('')
    await unwrap(
      browserApi.PUT('/api/v1/admin/invoices/settings/contact', {
        params: { query: { version: contact.version } },
        body: values,
      }),
    )
    setNews('Saved.')
    router.refresh()
  })
  const wrong = mistakes.fields

  return (
    // A new form when somebody saved, so that it shows the contact as the shop keeps it.
    <form {...form} key={contact.version} className="space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Customer care email"
        hint="Where shoppers write with a question or a complaint. Every page shows it, and a tap opens the email app."
        error={wrong.supportEmail}
      >
        {(field) => (
          <Input
            {...field}
            name="supportEmail"
            type="email"
            required
            maxLength={254}
            autoComplete="off"
            spellCheck={false}
            defaultValue={contact.supportEmail ?? ''}
          />
        )}
      </Field>
      <Field
        label="Customer care mobile number"
        hint="10 digits. Every page shows it, and a tap calls it."
        error={wrong.supportPhone}
      >
        {(field) => (
          <Input
            {...field}
            name="supportPhone"
            type="tel"
            required
            autoComplete="off"
            defaultValue={contact.supportPhone ?? ''}
          />
        )}
      </Field>
      <Field
        label="Grievance officer"
        hint="Who handles complaints, as the law asks every shop online to name: the name as on the GST certificate. Shoppers reach them at the email and the number above."
        error={wrong.grievanceOfficerName}
      >
        {(field) => (
          <Input
            {...field}
            name="grievanceOfficerName"
            required
            maxLength={100}
            autoComplete="off"
            defaultValue={contact.grievanceOfficerName ?? ''}
          />
        )}
      </Field>
      <Field
        label="Their designation"
        hint="Their job title, such as Proprietor."
        error={wrong.grievanceOfficerDesignation}
      >
        {(field) => (
          <Input
            {...field}
            name="grievanceOfficerDesignation"
            required
            maxLength={100}
            autoComplete="off"
            defaultValue={contact.grievanceOfficerDesignation ?? ''}
          />
        )}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" pending={pending}>
          Save customer care
        </Button>
        <ClosePart />
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </form>
  )
}
