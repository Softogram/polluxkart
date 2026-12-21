'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'

export type Courier = components['schemas']['CourierAdminView']

const FIELDS = ['name', 'trackingPage'] as const

const PAGE_HINT =
  "Open the courier's tracking page for one parcel, copy its address, and write {number} where its tracking number stands, such as https://courier.example/track/{number}. Leave it empty if the courier has no such page: shoppers then read the courier's name and the tracking number."

/**
 * Without a courier, it adds a new one and opens its page, where an admin can try a tracking number.
 * With one, it saves and stays.
 */
export function CourierForm({ courier }: { courier?: Courier }) {
  const router = useRouter()
  const [leaving, startLeaving] = useTransition()
  const [news, setNews] = useState('')
  const { form, mistakes, pending } = useForm(FIELDS, async ({ name, trackingPage }) => {
    setNews('')
    // An empty field means that the courier has no tracking page.
    const body = { name, trackingPage: trackingPage.trim() || null }
    if (courier) {
      await unwrap(
        browserApi.PUT('/api/v1/admin/shipping/couriers/{id}', {
          params: { path: { id: courier.id }, query: { version: courier.version } },
          body,
        }),
      )
      setNews('Saved.')
      startLeaving(() => router.refresh())
    } else {
      const { id } = await unwrap(browserApi.POST('/api/v1/admin/shipping/couriers', { body }))
      startLeaving(() => router.push(`/admin/couriers/${id}`))
    }
  })

  return (
    <form {...form} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Name"
        hint="As shoppers read it next to their tracking number, such as Delhivery."
        error={mistakes.fields.name}
      >
        {(field) => (
          <Input {...field} name="name" required maxLength={60} defaultValue={courier?.name} />
        )}
      </Field>
      <Field label="Tracking page" hint={PAGE_HINT} error={mistakes.fields.trackingPage}>
        {(field) => (
          <Input
            {...field}
            name="trackingPage"
            inputMode="url"
            autoComplete="off"
            spellCheck={false}
            maxLength={500}
            defaultValue={courier?.trackingPage ?? ''}
          />
        )}
      </Field>
      <Button type="submit" pending={pending || leaving}>
        {courier ? 'Save' : 'Add the courier'}
      </Button>
      {/* Empty until something was saved, and then read out. */}
      <p role="status" className="text-sm empty:hidden">
        {news}
      </p>
    </form>
  )
}
