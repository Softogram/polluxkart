'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { isSameRule, ruleInWords, type CashRule, type CashRuleForm } from '@/lib/cash-on-delivery'
import { AMOUNT, amountOf, paiseOf } from '@/lib/format'
import { Question } from '../Look'
import { SaveRow } from '../SaveRow'

const FIELDS = ['mostTotalPaise', 'openOrdersMost', 'feePaise'] as const

/**
 * Changes the rule of cash on delivery in three questions. Every shopper's checkout shows a change at once, so the form asks first. It
 * sends the version that the page showed, so that an admin never undoes what another one saved a moment before.
 * The API refuses limits that would let one shopper owe ₹2 lakh in cash, because the website works out no amount.
 */
export function CashForm({ rule }: { rule: CashRule }) {
  const router = useRouter()
  const [news, setNews] = useState('')
  const [question, setQuestion] = useState<{
    next: CashRuleForm
    answer: (yes: boolean) => void
  }>()

  const isMeant = (next: CashRuleForm) =>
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
      mostTotalPaise: paiseOf(values.mostTotalPaise.trim()),
      openOrdersMost: Number(values.openOrdersMost.trim()),
      feePaise: paiseOf(values.feePaise.trim()),
    }
    if (!(await isMeant(next))) return
    await unwrap(
      browserApi.PUT('/api/v1/admin/checkout/cash-on-delivery', {
        params: { query: { version: rule.version } },
        body: next,
      }),
    )
    setNews(`Saved. ${ruleInWords(next)}`)
    router.refresh()
  })

  return (
    // A new form when somebody saved, so that it shows the values that hold now.
    <form {...form} key={rule.version} aria-label="Change the rule" className="space-y-5">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Question number={1} title="How much may one order cost in cash?">
        <Field
          label="Highest total in cash, in rupees"
          hint="With every fee and GST, because the courier collects all of it. From ₹1 to ₹1,99,999.99."
          error={mistakes.fields.mostTotalPaise}
        >
          {(field) => (
            <div className="max-w-40">
              <Input
                {...field}
                name="mostTotalPaise"
                required
                inputMode="decimal"
                pattern={AMOUNT}
                defaultValue={amountOf(rule.mostTotalPaise)}
              />
            </div>
          )}
        </Field>
      </Question>
      <Question number={2} title="How many at once, for one shopper?">
        <Field
          label="Orders in cash at once"
          hint="Those on their way, the new one included. From 1 to 10."
          error={mistakes.fields.openOrdersMost}
        >
          {(field) => (
            <div className="max-w-24">
              <Input
                {...field}
                name="openOrdersMost"
                required
                inputMode="numeric"
                pattern="[0-9]{1,2}"
                defaultValue={String(rule.openOrdersMost)}
              />
            </div>
          )}
        </Field>
      </Question>
      <Question number={3} title="Does paying in cash cost more?">
        <Field
          label="Fee for paying in cash, in rupees"
          hint="With GST. 0 for none. At most ₹1,000."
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
      <SaveRow pending={pending} news={news} />
      <ConfirmDialog
        open={question !== undefined}
        title="Change the rule of Cash on Delivery?"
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
