'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { Courier } from '@/lib/couriers'
import { Question } from '../Look'
import { SaveRow } from '../SaveRow'

export type { Courier }

const FIELDS = ['name', 'trackingPage'] as const

const PAGE_HINT =
  "Such as https://courier.example/track/{number}. Leave it empty if the courier has no such page: shoppers then read the courier's name and the tracking number."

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
    <form
      {...form}
      aria-label={courier ? 'Change the courier' : 'Add a courier'}
      className="space-y-5"
    >
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Question number={1} title="What is it called?">
        <Field
          label="Name"
          hint="As shoppers read it next to their tracking number, such as Delhivery."
          error={mistakes.fields.name}
        >
          {(field) => (
            <Input {...field} name="name" required maxLength={60} defaultValue={courier?.name} />
          )}
        </Field>
      </Question>
      <Question number={2} title="Where do shoppers follow a parcel?">
        <ol className="list-inside list-decimal space-y-1 text-sm">
          <li>Open the courier&apos;s page for one parcel.</li>
          <li>Copy its address into the field below.</li>
          <li>Write {'{number}'} where the tracking number stands.</li>
        </ol>
        <Field
          label="Tracking page (optional)"
          hint={PAGE_HINT}
          error={mistakes.fields.trackingPage}
        >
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
      </Question>
      <SaveRow
        pending={pending || leaving}
        news={news}
        text={courier ? 'Save' : 'Add the courier'}
        line={null}
      />
    </form>
  )
}
