'use client'

import { useRouter } from 'next/navigation'
import { useState, useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Textarea } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'

const FIELDS = ['sentence'] as const

/**
 * Writes the sentence of the bar, changes it, and takes the bar away when the field is empty. It sends the version
 * that the page showed, so that an admin never undoes what another one saved a moment before.
 */
export function NewsBarForm({ bar }: { bar: components['schemas']['NewsBarAdminView'] }) {
  const router = useRouter()
  const [refreshing, startRefreshing] = useTransition()
  const [news, setNews] = useState('')
  const { form, mistakes, pending } = useForm(FIELDS, async ({ sentence }) => {
    setNews('')
    const next = sentence.trim() || null
    await unwrap(
      browserApi.PUT('/api/v1/admin/catalog/news-bar', {
        params: { query: { version: bar.version } },
        body: { sentence: next },
      }),
    )
    setNews(next ? 'Saved. Every page for shoppers shows it.' : 'Saved. There is no bar now.')
    startRefreshing(() => router.refresh())
  })

  return (
    <form {...form} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        // A new field when somebody saved, so that it shows the sentence as the shop keeps it.
        key={bar.version}
        label="Sentence (optional)"
        hint="At most 120 letters, as plain text without links. Only for real news, such as a day without deliveries, and never to hurry anybody. Leave it empty to take the bar away."
        error={mistakes.fields.sentence}
      >
        {(field) => (
          <Textarea
            {...field}
            name="sentence"
            rows={3}
            maxLength={120}
            autoComplete="off"
            defaultValue={bar.sentence ?? ''}
          />
        )}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" kind="outline" pending={pending || refreshing}>
          Save
        </Button>
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </form>
  )
}
