'use client'

import { useRouter } from 'next/navigation'
import { useId, useState, useTransition } from 'react'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { isLarge, KINDS, termsInWords, type Coupon, type Kind, type Terms } from '@/lib/coupons'
import { AMOUNT, amountOf, paiseOf } from '@/lib/format'
import { ChoiceTile, Question } from '../Look'
import { SaveRow } from '../SaveRow'

/** The names of the API, so that its mistakes land on their fields. */
const FIELDS = [
  'code',
  'kind',
  'percent',
  'amountPaise',
  'minimumOrderPaise',
  'maximumDiscountPaise',
  'startsOn',
  'endsOn',
  'totalLimit',
  'perShopperLimit',
] as const

type Values = Partial<Record<(typeof FIELDS)[number], string>>

/** What the fields hold, as the API takes it. A field of the other kind is not on the form, and sends nothing. */
export function termsOf(values: Values, kind: Kind): Terms {
  const paise = (value = '') => (value.trim() === '' ? null : paiseOf(value.trim()))
  const count = (value = '') => (value.trim() === '' ? null : Number(value.trim()))
  return {
    kind,
    percent: kind === 'PERCENT' ? count(values.percent) : null,
    amountPaise: kind === 'FIXED' ? paise(values.amountPaise) : null,
    minimumOrderPaise: paise(values.minimumOrderPaise),
    maximumDiscountPaise: kind === 'PERCENT' ? paise(values.maximumDiscountPaise) : null,
    startsOn: values.startsOn ?? '',
    endsOn: values.endsOn?.trim() ? values.endsOn : null,
    totalLimit: count(values.totalLimit),
    perShopperLimit: count(values.perShopperLimit) ?? 0,
  }
}

interface Props {
  /** The coupon to change. Without one, the form adds a new coupon and opens its page. */
  coupon?: Coupon
  /** Today in India, the first day of a new coupon unless the admin chooses another. */
  today: string
}

/**
 * Adds a coupon, or changes the terms of one: what it takes off, from which goods, on which days and how often. The
 * code of a coupon never changes, because shoppers may have it written down. A coupon that takes off a lot is asked
 * about first, because a wrong digit costs the shop money on every order. A change sends the version that the page
 * showed, so that an admin never undoes what another one saved a moment before.
 */
export function CouponForm({ coupon, today }: Props) {
  const router = useRouter()
  const [leaving, startLeaving] = useTransition()
  const takesOff = useId()
  const [news, setNews] = useState('')
  const [kind, setKind] = useState<Kind>(coupon?.kind ?? 'PERCENT')
  const [question, setQuestion] = useState<{ terms: Terms; answer: (yes: boolean) => void }>()

  const isMeant = (terms: Terms) =>
    isLarge(terms)
      ? new Promise<boolean>((resolve) => setQuestion({ terms, answer: resolve }))
      : true
  const answered = (yes: boolean) => {
    question?.answer(yes)
    setQuestion(undefined)
  }

  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    setNews('')
    const terms = termsOf(values, kind)
    if (!(await isMeant(terms))) return
    if (coupon) {
      await unwrap(
        browserApi.PUT('/api/v1/admin/promotions/coupons/{id}', {
          params: { path: { id: coupon.id }, query: { version: coupon.version } },
          body: terms,
        }),
      )
      setNews(`Saved. ${termsInWords(terms)}`)
      startLeaving(() => router.refresh())
    } else {
      const { id } = await unwrap(
        browserApi.POST('/api/v1/admin/promotions/coupons', {
          body: { code: (values.code ?? '').trim(), ...terms },
        }),
      )
      startLeaving(() => router.push(`/admin/coupons/${id}`))
    }
  })

  let number = 0
  const next = () => ++number

  return (
    // A new form when somebody saved, so that it shows the terms that hold now.
    <form
      {...form}
      key={coupon?.version}
      aria-label={coupon ? 'Change the coupon' : 'Add a coupon'}
      className="space-y-5"
    >
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      {!coupon && (
        <Question number={next()} title="What do shoppers type?">
          <Field
            label="Code"
            hint="Three to twenty letters and digits, such as DIWALI10. The shop keeps it in capitals, and it never changes."
            error={mistakes.fields.code}
          >
            {(field) => (
              <div className="max-w-60">
                <Input
                  {...field}
                  name="code"
                  required
                  minLength={3}
                  maxLength={20}
                  pattern="[A-Za-z0-9]{3,20}"
                  autoComplete="off"
                  autoCapitalize="characters"
                  spellCheck={false}
                />
              </div>
            )}
          </Field>
        </Question>
      )}

      <Question number={next()} title="What does it take off?" id={takesOff}>
        <div role="radiogroup" aria-labelledby={takesOff} className="grid gap-3 lg:grid-cols-2">
          {(Object.keys(KINDS) as Kind[]).map((each) => (
            <ChoiceTile
              key={each}
              name="kind"
              value={each}
              checked={kind === each}
              onChange={() => setKind(each)}
              title={KINDS[each].name}
              line={KINDS[each].hint}
            />
          ))}
        </div>
        {kind === 'PERCENT' ? (
          <div className="grid gap-4 lg:grid-cols-2">
            <Field
              label="Share in percent"
              hint="From 1 to 90, of the goods with GST. Never of the delivery."
              error={mistakes.fields.percent}
            >
              {(field) => (
                <div className="max-w-40">
                  <Input
                    {...field}
                    name="percent"
                    required
                    inputMode="numeric"
                    pattern="[0-9]{1,2}"
                    defaultValue={coupon?.percent ?? ''}
                  />
                </div>
              )}
            </Field>
            <Field
              label="Most off one order, in rupees (optional)"
              hint="Empty for no such limit."
              error={mistakes.fields.maximumDiscountPaise}
            >
              {(field) => (
                <div className="max-w-40">
                  <Input
                    {...field}
                    name="maximumDiscountPaise"
                    inputMode="decimal"
                    pattern={AMOUNT}
                    defaultValue={amountIn(coupon?.maximumDiscountPaise)}
                  />
                </div>
              )}
            </Field>
          </div>
        ) : (
          <Field
            label="Amount off in rupees"
            hint="From ₹1 to ₹1,00,000. An order always keeps at least ₹1 of its goods to pay."
            error={mistakes.fields.amountPaise}
          >
            {(field) => (
              <div className="max-w-40">
                <Input
                  {...field}
                  name="amountPaise"
                  required
                  inputMode="decimal"
                  pattern={AMOUNT}
                  defaultValue={amountIn(coupon?.amountPaise)}
                />
              </div>
            )}
          </Field>
        )}
      </Question>

      <Question number={next()} title="From which order on?">
        <Field
          label="Smallest order, in rupees (optional)"
          hint="The goods, with GST and before the discount. Empty for any order."
          error={mistakes.fields.minimumOrderPaise}
        >
          {(field) => (
            <div className="max-w-40">
              <Input
                {...field}
                name="minimumOrderPaise"
                inputMode="decimal"
                pattern={AMOUNT}
                defaultValue={amountIn(coupon?.minimumOrderPaise)}
              />
            </div>
          )}
        </Field>
      </Question>

      <Question number={next()} title="On which days?">
        <div className="flex flex-wrap gap-4">
          <Field label="First day" hint="From midnight in India." error={mistakes.fields.startsOn}>
            {(field) => (
              <Input
                {...field}
                name="startsOn"
                type="date"
                required
                defaultValue={coupon?.startsOn ?? today}
              />
            )}
          </Field>
          <Field
            label="Last day (optional)"
            hint="Until midnight in India. Empty for no end."
            error={mistakes.fields.endsOn}
          >
            {(field) => (
              <Input {...field} name="endsOn" type="date" defaultValue={coupon?.endsOn ?? ''} />
            )}
          </Field>
        </div>
      </Question>

      <Question number={next()} title="How often?">
        <div className="grid gap-4 lg:grid-cols-2">
          <Field
            label="All shoppers together (optional)"
            hint="Orders that may use it, from 1 to 10,00,000. Empty for no limit."
            error={mistakes.fields.totalLimit}
          >
            {(field) => (
              <div className="max-w-40">
                <Input
                  {...field}
                  name="totalLimit"
                  inputMode="numeric"
                  pattern="[0-9]{1,7}"
                  defaultValue={coupon?.totalLimit ?? ''}
                />
              </div>
            )}
          </Field>
          <Field
            label="One shopper"
            hint="Orders of one shopper, from 1 to 100. A cancelled order gives its use back."
            error={mistakes.fields.perShopperLimit}
          >
            {(field) => (
              <div className="max-w-24">
                <Input
                  {...field}
                  name="perShopperLimit"
                  required
                  inputMode="numeric"
                  pattern="[0-9]{1,3}"
                  defaultValue={coupon?.perShopperLimit ?? 1}
                />
              </div>
            )}
          </Field>
        </div>
      </Question>

      <SaveRow
        pending={pending || leaving}
        news={news}
        text={coupon ? 'Save' : 'Add the coupon'}
        line={null}
      />
      <ConfirmDialog
        open={question !== undefined}
        title={coupon ? 'Save a large discount?' : 'Add a large discount?'}
        confirm={coupon ? 'Save it' : 'Add it'}
        onConfirm={() => answered(true)}
        onClose={() => answered(false)}
      >
        {question && (
          <>
            <span className="block">{termsInWords(question.terms)}</span>
            <span className="block">
              Every order that uses it gets this much off, so please check each digit.
            </span>
          </>
        )}
      </ConfirmDialog>
    </form>
  )
}

const amountIn = (paise: number | null | undefined): string =>
  paise == null ? '' : amountOf(paise)
