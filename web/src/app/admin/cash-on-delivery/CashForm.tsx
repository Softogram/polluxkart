'use client'

import { useRouter } from 'next/navigation'
import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { isSameRule, ruleInWords, type CashRule, type CashRuleForm } from '@/lib/cash-on-delivery'
import { AMOUNT, amountOf, paiseOf } from '@/lib/format'

const FIELDS = ['mostTotalPaise', 'openOrdersMost', 'feePaise'] as const

/**
 * Changes the rule of cash on delivery. Every shopper's checkout shows a change at once, so the form asks first. It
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
    <form {...form} key={rule.version} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field
        label="Highest total in cash, in rupees"
        hint="The most that one order may cost when it is paid in cash, with every fee and GST. From ₹1 to ₹1,99,999.99."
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
      <Field
        label="Orders in cash at once"
        hint="How many orders paid in cash one shopper may have on their way at once, the new one included. From 1 to 10."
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
      <Field
        label="Fee for paying in cash, in rupees"
        hint="What paying in cash adds to an order, with GST. 0 for none. At most ₹1,000."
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
      <p className="text-sm text-muted-foreground">
        The orders at once times the highest total stay below ₹2 lakh, because India&apos;s income
        tax law forbids taking ₹2 lakh or more in cash from one person.
      </p>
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
