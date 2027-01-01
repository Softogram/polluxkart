'use client'

import { PackageMinus, PackagePlus, type LucideIcon } from 'lucide-react'
import { useRouter } from 'next/navigation'
import { useRef, useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input, Radio, Select, Textarea } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { CAUSES, causesFor, inUnits, type Cause } from '@/lib/stock'

/** From 1 to 10,000. */
const UNITS = '[ ]*([1-9][0-9]{0,3}|10000)[ ]*'

const AS: Record<Cause, string> = {
  DAMAGED: 'as damaged',
  LOST: 'as lost',
  COUNT_CORRECTION: 'as a counting correction',
  OTHER: 'for the reason in the note',
}

/**
 * The same change sent again, after the network failed, must count once. So a change keeps its key
 * until it is saved, and the next change gets a new one.
 */
function useChangeKey() {
  const key = useRef<string | null>(null)
  return {
    current: () => (key.current ??= crypto.randomUUID()),
    saved: () => {
      key.current = null
    },
  }
}

/** A whole number of units that the form takes, or null. */
function unitsIn(text: string): number | null {
  return new RegExp(`^${UNITS}$`).test(text) ? Number(text.trim()) : null
}

/** New units of a version arrived. The button says how many, and beside it what the stock becomes. */
export function ReceiveForm({ sku, onHand }: { sku: string; onHand: number }) {
  const router = useRouter()
  const element = useRef<HTMLFormElement>(null)
  const key = useChangeKey()
  const [news, setNews] = useState('')
  const [typed, setTyped] = useState<number | null>(null)

  const { form, mistakes, pending } = useForm(['quantity', 'note'], async (values) => {
    setNews('')
    const quantity = Number(values.quantity.trim())
    const { movement } = await unwrap(
      browserApi.POST('/api/v1/admin/inventory/stock/{sku}/receipts', {
        params: { path: { sku }, header: { 'Idempotency-Key': key.current() } },
        body: { quantity, note: values.note || null },
      }),
    )
    key.saved()
    element.current?.reset()
    setTyped(null)
    setNews(`${inUnits(quantity)} received. ${movement.onHandAfter} in the shop now.`)
    router.refresh()
  })
  const wrong = mistakes.fields

  return (
    <form {...form} ref={element} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field label="How many arrived" error={wrong.quantity}>
        {(field) => (
          <Input
            {...field}
            name="quantity"
            required
            inputMode="numeric"
            pattern={UNITS}
            onChange={(event) => setTyped(unitsIn(event.target.value))}
          />
        )}
      </Field>
      <Field
        label="Note (optional)"
        hint="Such as the supplier, or the number of the bill. Up to 500 letters."
        error={wrong.note}
      >
        {(field) => <Textarea {...field} name="note" rows={2} maxLength={500} />}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" size="phoneWide" pending={pending}>
          {typed === null ? 'Add the units' : `Add ${inUnits(typed)}`}
        </Button>
        {typed !== null && (
          // The page's number: the API adds to the number that it has then.
          <p className="text-sm">{`${onHand} in the shop become ${onHand + typed}.`}</p>
        )}
      </div>
      <p role="status" className="text-sm">
        {news}
      </p>
    </form>
  )
}

const HAPPENED: Record<'arrived' | 'wrong', { Drawing: LucideIcon; title: string; line: string }> =
  {
    arrived: { Drawing: PackagePlus, title: 'New units arrived', line: 'From a supplier' },
    wrong: {
      Drawing: PackageMinus,
      title: 'The number is wrong',
      line: 'Units are damaged or lost, or you counted them',
    },
  }

/** "What happened?" with two large choices, and below them only the form that fits. */
export function WhatHappened({ sku, what, onHand }: AdjustProps) {
  const [chosen, setChosen] = useState<keyof typeof HAPPENED | null>(null)
  return (
    <section aria-labelledby="what-happened" className="space-y-4">
      <h2 id="what-happened" className="font-heading text-xl font-semibold">
        What happened?
      </h2>
      <div className="grid gap-3 sm:grid-cols-2">
        {(Object.keys(HAPPENED) as (keyof typeof HAPPENED)[]).map((one) => {
          const { Drawing, title, line } = HAPPENED[one]
          return (
            <button
              key={one}
              type="button"
              aria-pressed={chosen === one}
              onClick={() => setChosen(one)}
              className={`flex min-h-11 items-center gap-4 rounded-xl border-2 bg-card p-4 text-left ${chosen === one ? 'border-primary-dark' : 'border-border hover:border-primary-dark'}`}
            >
              <Drawing aria-hidden className="size-8 shrink-0 text-secondary-foreground" />
              <span className="space-y-1">
                <span className="block font-semibold">{title}</span>
                <span className="block text-sm text-muted-foreground">{line}</span>
              </span>
            </button>
          )
        })}
      </div>
      {chosen && (
        <section
          aria-label={HAPPENED[chosen].title}
          className="space-y-4 rounded-xl border border-border bg-card p-5"
        >
          {chosen === 'arrived' ? (
            <ReceiveForm sku={sku} onHand={onHand} />
          ) : (
            <AdjustForm sku={sku} what={what} onHand={onHand} />
          )}
        </section>
      )}
    </section>
  )
}

interface AdjustProps {
  sku: string
  /** The product and the version, such as "Galaxy A56 (Black, 128 GB, code A56-BLK-128)". */
  what: string
  /** Units in the shop when the page was loaded. The API decides with the number it has then. */
  onHand: number
}

/** Units are damaged or lost, or the number was wrong. Taking units away asks first. */
export function AdjustForm({ sku, what, onHand }: AdjustProps) {
  const router = useRouter()
  const element = useRef<HTMLFormElement>(null)
  const key = useChangeKey()
  const [news, setNews] = useState('')
  const [takingAway, setTakingAway] = useState(true)
  const [question, setQuestion] = useState<{
    units: number
    cause: Cause
    answer: (yes: boolean) => void
  }>()

  const isMeant = (units: number, cause: Cause) =>
    new Promise<boolean>((resolve) => setQuestion({ units, cause, answer: resolve }))
  const answered = (yes: boolean) => {
    question?.answer(yes)
    setQuestion(undefined)
  }

  const { form, mistakes, pending } = useForm(['change', 'cause', 'note'], async (values) => {
    setNews('')
    const units = Number(values.change.trim())
    const cause = values.cause as Cause
    if (takingAway && !(await isMeant(units, cause))) return

    const { movement } = await unwrap(
      browserApi.POST('/api/v1/admin/inventory/stock/{sku}/adjustments', {
        params: { path: { sku }, header: { 'Idempotency-Key': key.current() } },
        body: { change: takingAway ? -units : units, cause, note: values.note || null },
      }),
    )
    key.saved()
    element.current?.reset()
    setTakingAway(true)
    const done = takingAway ? 'taken away' : 'added'
    setNews(`${inUnits(units)} ${done}. ${movement.onHandAfter} in the shop now.`)
    router.refresh()
  })
  const wrong = mistakes.fields

  return (
    <form {...form} ref={element} className="max-w-xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <fieldset className="space-y-1">
        <legend className="text-sm font-medium">What happened</legend>
        <Radio
          name="direction"
          checked={takingAway}
          onChange={() => setTakingAway(true)}
          label="Units are gone, or fewer are there than the number says"
        />
        <Radio
          name="direction"
          checked={!takingAway}
          onChange={() => setTakingAway(false)}
          label="More units are there than the number says"
        />
      </fieldset>
      <Field label={takingAway ? 'How many are gone' : 'How many more'} error={wrong.change}>
        {(field) => <Input {...field} name="change" required inputMode="numeric" pattern={UNITS} />}
      </Field>
      <Field label="Why" error={wrong.cause}>
        {(field) => (
          // A new list for the other direction, where damage and loss do not fit.
          <Select key={String(takingAway)} {...field} name="cause" required defaultValue="">
            <option value="">Please choose</option>
            {causesFor(takingAway).map((cause) => (
              <option key={cause} value={cause}>
                {CAUSES[cause]}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field
        label="Note"
        hint={'What happened, in a few words. Needed for "Other". Up to 500 letters.'}
        error={wrong.note}
      >
        {(field) => <Textarea {...field} name="note" rows={2} maxLength={500} />}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" kind="outline" pending={pending}>
          {takingAway ? 'Take them away' : 'Add them'}
        </Button>
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
      <ConfirmDialog
        open={question !== undefined}
        title={question ? `Take ${inUnits(question.units)} away?` : 'Take units away?'}
        confirm="Take them away"
        onConfirm={() => answered(true)}
        onClose={() => answered(false)}
      >
        {question && (
          <>
            {`${inUnits(question.units)} of ${what} leave the stock ${AS[question.cause]}.`}
            {question.units <= onHand &&
              ` ${onHand} in the shop become ${onHand - question.units}.`}
          </>
        )}
      </ConfirmDialog>
    </form>
  )
}
