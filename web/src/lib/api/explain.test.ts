import { readFileSync } from 'node:fs'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SHOP_NAME } from '@/lib/shop'
import { ApiError, type ErrorCode, type FieldError } from './errors'
import { explain, mistakesIn } from './explain'

const GENERAL = 'Something went wrong on our side. Please try again in a moment.'
const failedWith = (code: string, fieldErrors: { field: string; code: string }[] = []) =>
  new ApiError({
    code: code as ErrorCode,
    status: 400,
    requestId: 'request-1',
    fieldErrors: fieldErrors as FieldError[],
  })

afterEach(() => vi.unstubAllGlobals())

describe('explain', () => {
  const description = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: { schemas: { Problem: { properties: { code: { enum: string[] } } } } }
  }

  it.each(description.components.schemas.Problem.properties.code.enum)(
    'has a sentence for %s, without code, number or technical word',
    (code) => {
      const sentence = explain(failedWith(code))

      expect(sentence).toMatch(/^[A-Z].*\.$/)
      expect(sentence.replaceAll(SHOP_NAME, '')).not.toMatch(
        /_|\d|error|request|server|token|JSON/i,
      )
    },
  )

  it('blames our side for what only a mistake between our own services causes', () => {
    expect(explain(failedWith('order_holds_stock'))).toBe(GENERAL)
    expect(explain(failedWith('reservation_not_found'))).toBe(GENERAL)
    expect(explain(failedWith('move_key_reused'))).toBe(GENERAL)
    expect(explain(failedWith('payback_key_reused'))).toBe(GENERAL)
  })

  it('says why the goods of an invoice that was taken back cannot be sent again (#434)', () => {
    expect(explain(failedWith('invoice_taken_back'))).toBe(
      'A credit note took this invoice back, so its goods cannot be sent again with a delivery challan.',
    )
  })

  // W3 of docs/design/test/issue-431-e-way-bills.md
  it.each([
    [
      'eway_bill_needed',
      'This parcel needs an e-way bill. Make it on the e-way bill portal, then type its number.',
    ],
    [
      'eway_bill_number_invalid',
      'An e-way bill number has twelve digits. Please type it as the portal shows it.',
    ],
    [
      'eway_bill_number_used',
      'Another parcel has this e-way bill number already. Please check the number on the portal.',
    ],
  ])('says what is wrong with an e-way bill, on its field: %s', (code, sentence) => {
    expect(explain(failedWith(code))).toBe(sentence)
    expect(mistakesIn(failedWith(code), ['trackingNumber', 'ewayBillNumber'] as const)).toEqual({
      fields: { ewayBillNumber: sentence },
      form: null,
    })
  })

  // W3 of docs/design/test/issue-453-correct-tracking-number.md: a correction of a tracking number.
  it('puts a number that did not change under the field, and the rest above the form', () => {
    expect(
      mistakesIn(failedWith('tracking_number_unchanged'), ['trackingNumber', 'number'] as const),
    ).toEqual({
      fields: {
        trackingNumber:
          'This is the tracking number that the parcel has now. Please type the right one.',
      },
      form: null,
    })
    for (const code of ['tracking_number_changed', 'tracking_not_correctable'] as const) {
      const found = mistakesIn(failedWith(code), ['trackingNumber', 'number'] as const)
      expect(found.fields).toEqual({})
      expect(found.form).toContain('since you looked')
    }
    expect(explain(failedWith('correction_key_reused'))).toBe(GENERAL)
  })

  it('has a general sentence for whatever it does not know', () => {
    expect(explain(failedWith('a_code_of_tomorrow'))).toBe(GENERAL)
    expect(explain(failedWith('unreadable_answer'))).toBe(GENERAL)
    expect(explain(new TypeError('x is undefined'))).toBe(GENERAL)
    expect(explain(failedWith('constructor'))).toBe(GENERAL)
  })

  it('blames the connection of the shopper only where that can be the reason', () => {
    const onTheServer = explain(failedWith('unreachable'))
    vi.stubGlobal('window', {})
    const inTheBrowser = explain(failedWith('unreachable'))

    expect(inTheBrowser).toBe(
      `We could not reach ${SHOP_NAME}. Check your connection and try again.`,
    )
    expect(onTheServer).toBe(explain(failedWith('service_unavailable')))
  })
})

it.each([
  [1, 'a minute'],
  [60, 'a minute'],
  [61, '2 minutes'],
  [1200, '20 minutes'],
])('says how long to wait: %i seconds are %s', (waitSeconds, wait) => {
  const error = new ApiError({ code: 'rate_limited', status: 429, requestId: 'r', waitSeconds })

  expect(explain(error)).toBe(`That was a lot in a short time. Please wait ${wait} and try again.`)
})

describe('mistakesIn', () => {
  const FORM = ['name', 'address.pincode'] as const

  it('puts each mistake on its field', () => {
    const error = failedWith('validation_failed', [
      { field: 'name', code: 'required' },
      { field: 'address.pincode', code: 'invalid_format' },
    ])

    expect(mistakesIn(error, FORM)).toEqual({
      fields: {
        name: 'Please fill this in.',
        'address.pincode': 'This does not look right. Please check it.',
      },
      form: null,
    })
  })

  it('never drops one that belongs to no field', () => {
    const error = failedWith('validation_failed', [
      { field: 'name', code: 'a_code_of_tomorrow' },
      { field: 'couponCode', code: 'invalid' },
    ])

    expect(mistakesIn(error, FORM)).toEqual({
      fields: { name: 'Please check this.' },
      form: 'Something else in this form was not accepted. Please check it and try again.',
    })
  })

  it('says something even when the API names no field', () => {
    expect(mistakesIn(failedWith('validation_failed'), FORM).form).toBe(
      explain(failedWith('validation_failed')),
    )
  })

  it('puts an error that is about one field there, if the form has it', () => {
    const error = failedWith('password_too_common')

    expect(mistakesIn(error, ['email', 'password'])).toEqual({
      fields: { password: explain(error) },
      form: null,
    })
    expect(mistakesIn(error, FORM)).toEqual({ fields: {}, form: explain(error) })
  })

  it('explains every other error above the form', () => {
    expect(mistakesIn(failedWith('rate_limited'), FORM)).toEqual({
      fields: {},
      form: explain(failedWith('rate_limited')),
    })
  })
})
