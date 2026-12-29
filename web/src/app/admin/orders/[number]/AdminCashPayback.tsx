'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { recordPaybackAsAdmin, type AdminPaybackSent, type PaybackWay } from '@/lib/admin-return'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { AMOUNT, formatPaise, paiseOf } from '@/lib/format'
import type { AdminOrder } from '../words'

type Payable = Pick<AdminOrder, 'number' | 'mayRecordPayback' | 'totalPaise'>

/** Refusals after which the page loads the order again, to show where its cash stands now. */
const MOVED_ON = new Set<string>(['cash_paid_back_already', 'cash_not_owed', 'not_paid_in_cash'])

/** A refusal after which the admin may correct the dialog and send it again, with the same key. */
const TRY_AGAIN = new Set<string>(['payback_amount_wrong', 'validation_failed'])

/** The forms of the API (PaybackAsked), with the spaces at the ends that it drops. */
const FORMS = {
  amount: new RegExp(`^\\s*(?:${AMOUNT})\\s*$`),
  upiId: /^\s*[A-Za-z0-9._-]{2,64}@[A-Za-z0-9]{2,64}\s*$/,
  accountNumber: /^\s*[0-9]{9,18}\s*$/,
  ifsc: /^\s*[A-Za-z]{4}0[A-Za-z0-9]{6}\s*$/,
  reference: /^\s*[A-Za-z0-9]{6,35}\s*$/,
}

const WAYS: [PaybackWay, string][] = [
  ['UPI', 'UPI'],
  ['BANK_TRANSFER', 'Bank transfer (NEFT, RTGS or IMPS)'],
]

type Typed = {
  amount: string
  way: PaybackWay | ''
  upiId: string
  accountNumber: string
  ifsc: string
  reference: string
}
type Name = keyof Typed
type Wrong = Partial<Record<Name, string>>

const EMPTY: Typed = { amount: '', way: '', upiId: '', accountNumber: '', ifsc: '', reference: '' }

/** What is wrong with each field, if anything, before anything is sent. */
function wrongIn(typed: Typed, owed: number): Wrong {
  const wrong: Wrong = {}
  if (!FORMS.amount.test(typed.amount)) wrong.amount = 'Give the amount in rupees, such as 29999.'
  else if (paiseOf(typed.amount.trim()) !== owed)
    wrong.amount = `This order owes ${formatPaise(owed)}. Pay back the whole amount, and type what the bank's receipt says.`
  if (typed.way === '') wrong.way = 'Please choose how it was sent.'
  if (typed.way === 'UPI' && !FORMS.upiId.test(typed.upiId))
    wrong.upiId = 'Give the UPI ID, such as name@bank.'
  if (typed.way === 'BANK_TRANSFER' && !FORMS.accountNumber.test(typed.accountNumber))
    wrong.accountNumber = 'Give the account number: 9 to 18 digits.'
  if (typed.way === 'BANK_TRANSFER' && !FORMS.ifsc.test(typed.ifsc))
    wrong.ifsc = 'Give the IFSC: 11 letters and digits, such as SBIN0001234.'
  if (!FORMS.reference.test(typed.reference))
    wrong.reference =
      "Give the bank's reference: 6 to 35 letters and digits, without spaces or dashes."
  return wrong
}

/** The request: only the fields of the way that was chosen, as the API refuses the others. */
function sentOf(typed: Typed): AdminPaybackSent {
  const common = { amountPaise: paiseOf(typed.amount.trim()), reference: typed.reference.trim() }
  return typed.way === 'UPI'
    ? { ...common, way: 'UPI', upiId: typed.upiId.trim() }
    : {
        ...common,
        way: 'BANK_TRANSFER',
        accountNumber: typed.accountNumber.trim(),
        ifsc: typed.ifsc.trim(),
      }
}

/**
 * "Record the cash paid back" (#402), while the API says that the shop owes the cash of a returned order: paid in
 * cash, returned, and not paid back yet. The admin first sends the whole total from the shop's bank to the UPI ID or
 * bank account that the shopper gave by phone or email, and then records here what the bank's receipt says. The
 * fields start empty, so that nothing is recorded that the admin did not type, and each is checked in its form before
 * anything is sent. The page then loads the order again and says that the cash paid back is recorded, also for a
 * screen reader. The server decides everything; this only asks it and tells what it said.
 */
export function AdminCashPayback({ order }: { order: Payable }) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [typed, setTyped] = useState<Typed>(EMPTY)
  const [wrong, setWrong] = useState<Wrong>({})
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog: a second press after an answer that never came records nothing more. A second press
  // while the first is worked on cannot happen: the dialog switches its button off until the answer comes.
  const key = useRef('')
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const owed = order.totalPaise

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setTyped(EMPTY)
    setWrong({})
    setMistake('')
    setAsking(true)
  }

  function type(name: Name, value: string) {
    const next = { ...typed, [name]: value }
    setTyped(next)
    // A message goes once its field is right, and never comes before the admin pressed.
    if (wrong[name] && !wrongIn(next, owed)[name])
      setWrong((was) => ({ ...was, [name]: undefined }))
  }

  async function confirm() {
    const found = wrongIn(typed, owed)
    setWrong(found)
    if (Object.values(found).some(Boolean)) return
    setPending(true)
    setMistake('')
    try {
      await recordPaybackAsAdmin(order.number, sentOf(typed), key.current)
      setAsking(false)
      setNews('The cash paid back is recorded.')
      router.refresh()
    } catch (error) {
      setMistake(explain(error))
      // A refusal stays a refusal, so the dialog closes, unless the admin can correct what they typed. Without an
      // answer, the same key can go again.
      if (
        error instanceof ApiError &&
        error.status >= 400 &&
        error.status < 500 &&
        !TRY_AGAIN.has(error.code)
      ) {
        setAsking(false)
        if (MOVED_ON.has(error.code)) router.refresh()
      }
    } finally {
      setPending(false)
    }
  }

  // Once paid back, the cash is owed no more, so the news can stand as long as the page.
  if (!order.mayRecordPayback && !news && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {order.mayRecordPayback && (
        <Button aria-disabled={!canPress || undefined} onClick={ask}>
          Record the cash paid back
        </Button>
      )}
      {/* Empty until the payback is recorded, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {order.mayRecordPayback && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Recording the cash paid back needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={`Record the cash paid back for order ${order.number}?`}
        confirm="Record the cash paid back"
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <div className="space-y-2">
            <p>
              {`Send ${formatPaise(owed)} from the shop's bank first, to the UPI ID or bank account that the shopper gave by phone or email, after checking it with them. Then record it here, once.`}
            </p>
            <p>
              The shopper gets an email that names the amount and the bank&apos;s reference, never
              the UPI ID or the account. This cannot be undone.
            </p>
          </div>
          <div className="space-y-4 text-foreground">
            <Field
              label="Amount sent, in rupees"
              hint="As the bank's receipt says it."
              error={wrong.amount}
            >
              {(field) => (
                <Input
                  {...field}
                  value={typed.amount}
                  inputMode="decimal"
                  autoComplete="off"
                  disabled={pending}
                  onChange={(event) => type('amount', event.target.value)}
                />
              )}
            </Field>
            <Field label="How it was sent" error={wrong.way}>
              {(field) => (
                <Select
                  {...field}
                  value={typed.way}
                  disabled={pending}
                  onChange={(event) => type('way', event.target.value)}
                >
                  <option value="">Choose how</option>
                  {WAYS.map(([value, words]) => (
                    <option key={value} value={value}>
                      {words}
                    </option>
                  ))}
                </Select>
              )}
            </Field>
            {typed.way === 'UPI' && (
              <Field
                label="UPI ID"
                hint="As the shopper gave it, and you checked it with them."
                error={wrong.upiId}
              >
                {(field) => (
                  <Input
                    {...field}
                    value={typed.upiId}
                    autoComplete="off"
                    spellCheck={false}
                    disabled={pending}
                    onChange={(event) => type('upiId', event.target.value)}
                  />
                )}
              </Field>
            )}
            {typed.way === 'BANK_TRANSFER' && (
              <>
                <Field
                  label="Account number"
                  hint="As the shopper gave it, and you checked it with them."
                  error={wrong.accountNumber}
                >
                  {(field) => (
                    <Input
                      {...field}
                      value={typed.accountNumber}
                      inputMode="numeric"
                      autoComplete="off"
                      disabled={pending}
                      onChange={(event) => type('accountNumber', event.target.value)}
                    />
                  )}
                </Field>
                <Field label="IFSC" hint="The code of the branch." error={wrong.ifsc}>
                  {(field) => (
                    <Input
                      {...field}
                      value={typed.ifsc}
                      autoComplete="off"
                      autoCapitalize="characters"
                      spellCheck={false}
                      disabled={pending}
                      onChange={(event) => type('ifsc', event.target.value)}
                    />
                  )}
                </Field>
              </>
            )}
            <Field
              label="The bank's reference"
              hint="The UTR or UPI number on the bank's receipt. The shopper's bank statement shows the same."
              error={wrong.reference}
            >
              {(field) => (
                <Input
                  {...field}
                  value={typed.reference}
                  autoComplete="off"
                  autoCapitalize="characters"
                  spellCheck={false}
                  disabled={pending}
                  onChange={(event) => type('reference', event.target.value)}
                />
              )}
            </Field>
          </div>
          {mistake && asking && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

const nothingToWatch = () => () => {}
