'use client'

import { useRef, useState, useSyncExternalStore, type SyntheticEvent } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, Input } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { cashOf, isPincode, sentenceOf } from '@/lib/delivery'

const NOT_A_PINCODE = 'A pincode has six digits and does not begin with 0.'
const FAILED = 'We could not check delivery just now. Try again in a moment.'

/**
 * How long delivery to a pincode takes, asked from the browser when the shopper presses "Check". So the
 * page that the server builds stays the same for everybody. The pincode is kept only while the page is
 * open: nothing goes into a cookie or the browser's storage, and the next page asks again.
 *
 * Cash on delivery is named only after a check, and only where admins offer it, so that no shopper reads
 * a promise that does not hold for their pincode.
 */
export function DeliveryCheck() {
  const field = useRef<HTMLInputElement>(null)
  const asked = useRef(0)
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  const [cash, setCash] = useState<string | null>(null)
  const [pending, setPending] = useState(false)
  // Without our script, pressing "Check" would send the form to the page itself, and change nothing.
  const canCheck = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  async function check(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const pincode = field.current!.value.trim()
    if (!isPincode(pincode)) {
      setMistake(NOT_A_PINCODE)
      setNews('')
      setCash(null)
      field.current!.focus()
      return
    }
    // Only the answer for the last pincode counts, when somebody checks twice quickly.
    const mine = ++asked.current
    setMistake('')
    setNews(`Checking delivery to ${pincode}...`)
    setCash(null)
    setPending(true)
    let sentence, cashLine
    try {
      const estimate = await unwrap(
        browserApi.GET('/api/v1/delivery-estimate', { params: { query: { pincode } } }),
      )
      ;[sentence, cashLine] = [sentenceOf(estimate), cashOf(estimate)]
    } catch {
      ;[sentence, cashLine] = [FAILED, null]
    }
    if (mine !== asked.current) return
    setNews(sentence)
    setCash(cashLine)
    setPending(false)
  }

  return (
    <form
      aria-label="Delivery"
      method="post"
      noValidate
      onSubmit={(event) => void check(event)}
      className="space-y-2"
    >
      <Field label="Delivery to your pincode" error={mistake}>
        {(control) => (
          <div className="flex max-w-xs gap-2">
            <Input
              {...control}
              ref={field}
              name="pincode"
              inputMode="numeric"
              autoComplete="postal-code"
              maxLength={6}
            />
            <Button type="submit" kind="outline" pending={pending} disabled={!canCheck}>
              Check
            </Button>
          </div>
        )}
      </Field>
      {/* One region, so that a screen reader says both sentences together. */}
      <div role="status" className="space-y-1 text-sm font-medium">
        <p>{news}</p>
        {cash && <p>{cash}</p>}
      </div>
      <p className="hidden text-sm text-muted-foreground noscript:block">
        Checking delivery needs JavaScript.
      </p>
    </form>
  )
}

const nothingToWatch = () => () => {}
