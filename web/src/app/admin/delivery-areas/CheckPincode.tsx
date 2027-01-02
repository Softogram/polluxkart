'use client'

import type { Route } from 'next'
import { useId, useRef, useState, type SyntheticEvent } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { STATES } from '@/lib/address'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { cashOf, isPincode, sentenceOf } from '@/lib/delivery'
import { becauseOf, pointText, type Check } from '@/lib/delivery-areas'
import { Slip } from '../Look'

const NOT_A_PINCODE = 'A pincode has six digits and does not begin with 0.'

/** Which area answers for a pincode, why, and what a shopper there reads. */
export function CheckPincode() {
  const field = useRef<HTMLInputElement>(null)
  const title = useId()
  const [mistake, setMistake] = useState('')
  const [failed, setFailed] = useState('')
  const [check, setCheck] = useState<Check | null>(null)
  const [pending, setPending] = useState(false)

  async function ask(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const pincode = field.current!.value.trim()
    setCheck(null)
    setFailed('')
    if (!isPincode(pincode)) {
      setMistake(NOT_A_PINCODE)
      field.current!.focus()
      return
    }
    setMistake('')
    setPending(true)
    try {
      setCheck(
        await unwrap(
          browserApi.GET('/api/v1/admin/inventory/delivery-areas/check', {
            params: { query: { pincode } },
          }),
        ),
      )
    } catch (error) {
      setFailed(explain(error))
    } finally {
      setPending(false)
    }
  }

  return (
    <section
      aria-labelledby={title}
      className="flex flex-col gap-4 rounded-xl bg-secondary p-5 text-secondary-foreground lg:flex-row"
    >
      <div className="space-y-3 lg:w-80 lg:shrink-0">
        <h2 id={title} className="font-heading text-lg font-semibold">
          What does a shopper read?
        </h2>
        {/* On white, because a mistake in red does not stand out enough on the sage. */}
        <Slip>
          <form
            aria-label="Check a pincode"
            method="post"
            noValidate
            onSubmit={(event) => void ask(event)}
          >
            <Field label="Pincode" error={mistake}>
              {(control) => (
                <div className="flex gap-2">
                  <Input
                    {...control}
                    ref={field}
                    name="pincode"
                    inputMode="numeric"
                    maxLength={6}
                  />
                  <Button type="submit" kind="outline" pending={pending}>
                    Check
                  </Button>
                </div>
              )}
            </Field>
          </form>
          {failed && <FormAlert>{failed}</FormAlert>}
        </Slip>
      </div>
      <div className="min-w-0 flex-1 text-sm">
        {!check && (
          <p className="lg:pt-10">
            Type a pincode, and see which area answers for it, why, and what a shopper there reads.
          </p>
        )}
        <div role="status">
          {check && (
            <Slip>
              <Answer check={check} />
            </Slip>
          )}
        </div>
      </div>
    </section>
  )
}

function Answer({ check }: { check: Check }) {
  const estimate = { ...check, state: check.state ?? null, district: check.district ?? null }
  if (!check.district || !check.state) {
    return (
      <p>{`The shop does not know the pincode ${check.pincode}. No area answers for it until an import brings it.`}</p>
    )
  }
  const point =
    check.latitude != null && check.longitude != null
      ? `Its point is ${pointText({ latitude: check.latitude, longitude: check.longitude })}.`
      : 'It has no point, so no circle covers it.'
  const cash = cashOf(estimate)
  return (
    <>
      <p>{`${check.pincode} is in ${check.district}, ${STATES[check.state]}. ${point}`}</p>
      <p>
        <TextLink href={`/admin/delivery-areas/${check.area}` as Route}>{check.areaName}</TextLink>
        {` answers, because ${becauseOf(check)}.`}
      </p>
      <p className="font-medium">{`Shoppers read: ${sentenceOf(estimate)}${cash ? ` ${cash}` : ''}`}</p>
      {check.alsoCoveredBy.length > 0 && (
        <p className="text-muted-foreground">
          {`Lower in the list, ${check.alsoCoveredBy.join(', ')} ${check.alsoCoveredBy.length === 1 ? 'covers' : 'cover'} it too.`}
        </p>
      )}
    </>
  )
}
