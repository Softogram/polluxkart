'use client'

import { useRouter } from 'next/navigation'
import { useId, useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input, Radio } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { isSameRule, ruleInWords, type DeliveryFee, type FeeRule } from '@/lib/delivery-fee'
import { AMOUNT, amountOf, paiseOf } from '@/lib/format'
import { Question } from '../Look'
import { SaveRow } from '../SaveRow'

const FIELDS = ['feePaise', 'freeFromPaise', 'free'] as const

/**
 * Changes the rule of the delivery fee in two questions. Every shopper's checkout shows a change at once, so the
 * form asks first, with the old and the new rule. It sends the version that the page showed, so that an admin never
 * undoes what another one saved a moment before.
 */
export function FeeForm({ rule }: { rule: DeliveryFee }) {
  const router = useRouter()
  const free = useId()
  const [news, setNews] = useState('')
  const [isFreeFrom, setFreeFrom] = useState(rule.freeFromPaise != null)
  const [question, setQuestion] = useState<{ next: FeeRule; answer: (yes: boolean) => void }>()

  const isMeant = (next: FeeRule) =>
    isSameRule(next, rule)
      ? true
      : new Promise<boolean>((resolve) => setQuestion({ next, answer: resolve }))
  const answered = (yes: boolean) => {
    question?.answer(yes)
    setQuestion(undefined)
  }

  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    setNews('')
    const next = {
      feePaise: paiseOf(values.feePaise.trim()),
      freeFromPaise: values.free === 'yes' ? paiseOf(values.freeFromPaise.trim()) : null,
    }
    if (!(await isMeant(next))) return
    await unwrap(
      browserApi.PUT('/api/v1/admin/checkout/delivery-fee', {
        params: { query: { version: rule.version } },
        body: next,
      }),
    )
    setNews(`Saved. ${ruleInWords(next)}`)
    router.refresh()
  })

  return (
    // A new form when somebody saved, so that it shows the amounts that hold now.
    <form {...form} key={rule.version} aria-label="Change the rule" className="space-y-5">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Question number={1} title="What does delivery cost?">
        <Field
          label="Delivery fee in rupees"
          hint="With GST. 0 makes delivery free for every order. At most ₹10,000."
          error={mistakes.fields.feePaise}
        >
          {(field) => (
            <div className="max-w-40">
              <Input
                {...field}
                name="feePaise"
                required
                inputMode="decimal"
                pattern={AMOUNT}
                defaultValue={amountOf(rule.feePaise)}
              />
            </div>
          )}
        </Field>
      </Question>
      <Question number={2} title="Is it free for larger orders?" id={free}>
        <div role="radiogroup" aria-labelledby={free}>
          <Radio
            name="free"
            value="yes"
            label="Yes, from this much"
            defaultChecked={isFreeFrom}
            onChange={() => setFreeFrom(true)}
          />
          {isFreeFrom && (
            <div className="pb-3 pl-7">
              <Field
                label="Free delivery from, in rupees"
                hint="What the shopper pays for the goods, with GST and after any discount."
                error={mistakes.fields.freeFromPaise}
              >
                {(field) => (
                  <div className="max-w-40">
                    <Input
                      {...field}
                      name="freeFromPaise"
                      required
                      inputMode="decimal"
                      pattern={AMOUNT}
                      defaultValue={rule.freeFromPaise == null ? '' : amountOf(rule.freeFromPaise)}
                    />
                  </div>
                )}
              </Field>
            </div>
          )}
          <Radio
            name="free"
            value="no"
            label="No, every order pays"
            defaultChecked={!isFreeFrom}
            onChange={() => setFreeFrom(false)}
          />
        </div>
      </Question>
      <SaveRow pending={pending} news={news} />
      <ConfirmDialog
        open={question !== undefined}
        title="Change the delivery fee?"
        confirm="Save it"
        onConfirm={() => answered(true)}
        onClose={() => answered(false)}
      >
        {question && (
          <>
            <span className="block">Now: {ruleInWords(rule)}</span>
            <span className="block">After saving: {ruleInWords(question.next)}</span>
            <span className="block">Every checkout shows it at once.</span>
          </>
        )}
      </ConfirmDialog>
    </form>
  )
}
