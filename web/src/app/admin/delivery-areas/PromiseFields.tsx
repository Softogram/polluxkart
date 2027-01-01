'use client'

import { Checkbox, Field, Input, Radio } from '@/components/ui/Field'
import type { Rule } from '@/lib/delivery'
import type { Draft, DraftField } from '@/lib/delivery-areas'
import type { Mistakes } from '@/lib/api/explain'

const CHOICES: Record<Rule, string> = {
  IN_DAYS: 'Yes, in a number of days',
  NOT_DELIVERED: 'No, not yet',
  NOT_DECIDED: 'Not decided yet',
}

type Promised = Pick<Draft, 'rule' | 'fewestDays' | 'mostDays' | 'cashOnDelivery'>

interface Props {
  /** Such as "Do we deliver there?", the heading of the box that holds these fields. */
  question: string
  promise: Promised
  change: (promise: Partial<Promised>) => void
  mistakes: Mistakes<DraftField>['fields']
}

/**
 * What shoppers of an area read: whether the shop delivers, in how many days, and whether they may pay in
 * cash. Cash on delivery only goes with days, so its box is cleared and closed for the other choices.
 */
export function PromiseFields({ question, promise, change, mistakes }: Props) {
  const isYes = promise.rule === 'IN_DAYS'
  return (
    <fieldset className="space-y-2">
      {/* The heading of the question box says it too; the group takes its name for a screen reader. */}
      <legend className="sr-only">{question}</legend>
      {(Object.keys(CHOICES) as Rule[]).map((choice) => (
        <div key={choice} className="space-y-2">
          <Radio
            name="rule"
            value={choice}
            checked={promise.rule === choice}
            onChange={() =>
              change({
                rule: choice,
                cashOnDelivery: choice === 'IN_DAYS' && promise.cashOnDelivery,
              })
            }
            label={CHOICES[choice]}
          />
          {choice === 'IN_DAYS' && (
            <div className="space-y-2 pl-7">
              <div className="flex flex-wrap gap-4">
                {(['fewestDays', 'mostDays'] as const).map((name) => (
                  <Field
                    key={name}
                    label={name === 'fewestDays' ? 'Fewest days' : 'Most days'}
                    error={mistakes[name]}
                  >
                    {(field) => (
                      <div className="max-w-24">
                        <Input
                          {...field}
                          name={name}
                          inputMode="numeric"
                          disabled={!isYes}
                          value={promise[name]}
                          onChange={(event) => change({ [name]: event.target.value })}
                        />
                      </div>
                    )}
                  </Field>
                ))}
              </div>
              <p className="text-sm text-muted-foreground">
                From the order to the shopper&apos;s door, from 1 to 30. The same number twice says
                one number of days.
              </p>
              <Checkbox
                name="cashOnDelivery"
                checked={isYes && promise.cashOnDelivery}
                disabled={!isYes}
                aria-invalid={mistakes.cashOnDelivery ? true : undefined}
                onChange={(event) => change({ cashOnDelivery: event.target.checked })}
                label="Offer Cash on Delivery here"
              />
              {mistakes.cashOnDelivery && (
                <p className="text-sm text-destructive">{mistakes.cashOnDelivery}</p>
              )}
            </div>
          )}
        </div>
      ))}
    </fieldset>
  )
}
