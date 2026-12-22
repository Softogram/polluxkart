'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { isSameRule, ruleInWords, type DeliveryFee, type FeeRule } from '@/lib/delivery-fee'
import { AMOUNT, amountOf, paiseOf } from '@/lib/format'

const FIELDS = ['feePaise', 'freeFromPaise'] as const

/**
 * Changes the rule of the delivery fee. Every shopper's checkout shows a change at once, so the form asks first. It
 * sends the version that the page showed, so that an admin never undoes what another one saved a moment before.
 */
export function FeeForm({ rule }: { rule: DeliveryFee }) {
  const router = useRouter()
  const [news, setNews] = useState('')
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
    const from = values.freeFromPaise.trim()
    const next = {
      feePaise: paiseOf(values.feePaise.trim()),
      freeFromPaise: from === '' ? null : paiseOf(from),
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
    <form {...form} key={rule.version} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Delivery fee in rupees"
        hint="What an order pays for delivery, with GST. 0 makes delivery free for every order. At most ₹10,000."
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
      <Field
        label="Free delivery from, in rupees (optional)"
        hint="Orders whose goods come to this much or more, with GST, are delivered free. Leave it empty when every order pays the fee."
        error={mistakes.fields.freeFromPaise}
      >
        {(field) => (
          <div className="max-w-40">
            <Input
              {...field}
              name="freeFromPaise"
              inputMode="decimal"
              pattern={AMOUNT}
              defaultValue={rule.freeFromPaise == null ? '' : amountOf(rule.freeFromPaise)}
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
