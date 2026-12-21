'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { fewerThan, type LowStockLimit } from '@/lib/low-stock'

/** From 0 to 1,000. */
const UNITS = '[ ]*([0-9]|[1-9][0-9]{1,2}|1000)[ ]*'

/**
 * What "low" means for the whole shop. It sends the version of the limit that the page showed, so that
 * an admin never undoes what another one saved a moment before.
 */
export function LimitForm({ limit }: { limit: LowStockLimit }) {
  const router = useRouter()
  const [news, setNews] = useState('')

  const { form, mistakes, pending } = useForm(['units'], async (values) => {
    setNews('')
    const units = Number(values.units.trim())
    await unwrap(
      browserApi.PUT('/api/v1/admin/inventory/low-stock-limit', {
        params: { query: { version: limit.version } },
        body: { units },
      }),
    )
    setNews(`Saved. A version runs low when ${fewerThan(units)} can still be sold.`)
    router.refresh()
  })

  return (
    // A new form when somebody saved, so that it shows the number that holds now.
    <form {...form} key={limit.version} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Runs low at"
        hint="How many can still be sold, or fewer, from 0 to 1,000. With 0, only what is out of stock is listed."
        error={mistakes.fields.units}
      >
        {(field) => (
          <div className="max-w-32">
            <Input
              {...field}
              name="units"
              required
              inputMode="numeric"
              pattern={UNITS}
              defaultValue={String(limit.units)}
            />
          </div>
        )}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" kind="outline" pending={pending}>
          Save
        </Button>
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </form>
  )
}
