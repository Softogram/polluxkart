'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Radio } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { STATES } from '@/lib/address'
import { browserApi } from '@/lib/api/browser'
import { ApiError, unwrap } from '@/lib/api/errors'
import { savedOf, type Rule, type Zone } from '@/lib/delivery'

/** From 1 to 30, the days that the API takes. */
const DAYS = '[ ]*([1-9]|[12][0-9]|30)[ ]*'

const CHOICES: Record<Rule, string> = {
  IN_DAYS: 'Yes, in a number of days',
  NOT_DELIVERED: 'No, not yet',
  NOT_DECIDED: 'Not decided yet',
}

/**
 * Whether the shop delivers to one state, and in how many days. It sends the version of the zone that the
 * page showed, so that an admin never undoes what another one saved a moment before.
 */
export function ZoneForm({ zone }: { zone: Zone }) {
  const [news, setNews] = useState('')
  // A new form when somebody saved, so that it shows what holds now.
  return <Choices key={zone.version} zone={zone} news={news} setNews={setNews} />
}

interface ChoicesProps {
  zone: Zone
  news: string
  setNews: (news: string) => void
}

function Choices({ zone, news, setNews }: ChoicesProps) {
  const router = useRouter()
  const [rule, setRule] = useState<Rule>(zone.rule)
  const isYes = rule === 'IN_DAYS'
  const name = STATES[zone.state]

  const { form, mistakes, pending } = useForm(
    ['rule', 'fewestDays', 'mostDays'],
    async (values) => {
      setNews('')
      const [fewestDays, mostDays] = isYes
        ? [Number(values.fewestDays.trim()), Number(values.mostDays.trim())]
        : [undefined, undefined]
      // The API refuses the same, with the same words.
      if (fewestDays! > mostDays!) {
        throw new ApiError({ code: 'days_do_not_fit', status: 400, requestId: null })
      }
      await unwrap(
        browserApi.PUT('/api/v1/admin/inventory/delivery-zones/{state}', {
          params: { path: { state: zone.state }, query: { version: zone.version } },
          body: { rule, fewestDays, mostDays },
        }),
      )
      setNews(
        savedOf({
          state: zone.state,
          rule,
          fewestDays: fewestDays ?? null,
          mostDays: mostDays ?? null,
        }),
      )
      router.refresh()
    },
  )

  return (
    <form {...form} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <fieldset className="space-y-2">
        <legend className="mb-2 text-lg font-semibold">{`Do we deliver to ${name}?`}</legend>
        {(Object.keys(CHOICES) as Rule[]).map((choice) => (
          <div key={choice} className="space-y-2">
            <Radio
              name="rule"
              value={choice}
              checked={rule === choice}
              onChange={() => setRule(choice)}
              label={CHOICES[choice]}
            />
            {choice === 'IN_DAYS' && (
              <div className="space-y-2 pl-7">
                <div className="flex flex-wrap gap-4">
                  <Field label="Fewest days" error={mistakes.fields.fewestDays}>
                    {(field) => (
                      <div className="max-w-24">
                        <Input
                          {...field}
                          name="fewestDays"
                          inputMode="numeric"
                          required={isYes}
                          disabled={!isYes}
                          pattern={isYes ? DAYS : undefined}
                          defaultValue={zone.fewestDays ?? ''}
                        />
                      </div>
                    )}
                  </Field>
                  <Field label="Most days" error={mistakes.fields.mostDays}>
                    {(field) => (
                      <div className="max-w-24">
                        <Input
                          {...field}
                          name="mostDays"
                          inputMode="numeric"
                          required={isYes}
                          disabled={!isYes}
                          pattern={isYes ? DAYS : undefined}
                          defaultValue={zone.mostDays ?? ''}
                        />
                      </div>
                    )}
                  </Field>
                </div>
                <p className="text-sm text-muted-foreground">
                  From the order to the shopper&apos;s door, from 1 to 30. The same number twice
                  says one number of days.
                </p>
              </div>
            )}
          </div>
        ))}
      </fieldset>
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
