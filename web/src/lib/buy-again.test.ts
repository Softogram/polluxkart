// @vitest-environment jsdom
import { cleanup, renderHook } from '@testing-library/react'
import { afterEach, beforeEach, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import { boughtOf, CASE, CHARGER, PHONE } from '@/test/buy-again'
import { BLACK, cartOf } from '@/test/cart'
import { buyAgain, noteOf, summaryOf, type BoughtLine } from './buy-again'
import { forgetCart, useKnownCart } from './known-cart'

beforeEach(forgetCart)
afterEach(cleanup)

const BUY_AGAIN = '/api/v1/orders/{number}/buy-again'

// T1
it.each([
  [
    'everything is in',
    boughtOf(PHONE, CASE, CHARGER),
    "Everything from this order is in your cart, at today's prices.",
  ],
  [
    'a line was in the cart already',
    boughtOf(PHONE, { ...CASE, outcome: 'ALREADY_IN_CART' }),
    "Everything from this order is in your cart, at today's prices.",
  ],
  [
    'two of three are in',
    boughtOf(PHONE, { ...CASE, outcome: 'NOT_ON_SALE' }, CHARGER),
    "2 of 3 products from this order are in your cart, at today's prices.",
  ],
  [
    'one of three is in',
    boughtOf(PHONE, { ...CASE, outcome: 'OUT_OF_STOCK' }, { ...CHARGER, outcome: 'CART_FULL' }),
    "1 of 3 products from this order is in your cart, at today's prices.",
  ],
  [
    'nothing is in',
    boughtOf({ ...PHONE, outcome: 'NOT_ON_SALE' }, { ...CASE, outcome: 'OUT_OF_STOCK' }),
    'Nothing from this order could go into your cart.',
  ],
])('sums up when %s', (_, bought, sentence) => {
  expect(summaryOf(bought)).toBe(sentence)
})

// T2
it.each<[BoughtLine['outcome'], boolean, string | null]>([
  ['PUT_IN', false, null],
  [
    'PUT_IN',
    true,
    'Samsung Galaxy A56, Black, 128 GB: in your cart, but we do not have that many in stock just now.',
  ],
  ['ALREADY_IN_CART', false, 'Samsung Galaxy A56, Black, 128 GB: it was in your cart already.'],
  [
    'ALREADY_IN_CART',
    true,
    'Samsung Galaxy A56, Black, 128 GB: it was in your cart already, but we do not have that many in stock just now.',
  ],
  ['NOT_ON_SALE', false, 'Samsung Galaxy A56, Black, 128 GB: no longer on sale.'],
  ['OUT_OF_STOCK', false, 'Samsung Galaxy A56, Black, 128 GB: out of stock just now.'],
  [
    'CART_FULL',
    false,
    'Samsung Galaxy A56, Black, 128 GB: your cart is full. It holds at most 50 different products.',
  ],
])('names a line %s, with fewer in stock %s', (outcome, fewerInStock, note) => {
  expect(noteOf({ ...PHONE, outcome, fewerInStock })).toBe(note)
})

it('names a product of one version without a comma', () => {
  expect(noteOf({ ...CASE, outcome: 'NOT_ON_SALE' })).toBe('Spigen Clear Case: no longer on sale.')
})

// T3
it('says no code of the API in any sentence', () => {
  const outcomes: BoughtLine['outcome'][] = [
    'PUT_IN',
    'ALREADY_IN_CART',
    'NOT_ON_SALE',
    'OUT_OF_STOCK',
    'CART_FULL',
  ]
  const sentences = outcomes.flatMap((outcome) =>
    [false, true].map((fewerInStock) => noteOf({ ...PHONE, outcome, fewerInStock }) ?? ''),
  )
  sentences.push(
    summaryOf(boughtOf(PHONE)),
    summaryOf(boughtOf({ ...PHONE, outcome: 'CART_FULL' })),
  )

  for (const sentence of sentences) {
    expect(sentence).not.toMatch(/[A-Z]{2,}_[A-Z]+|fewerInStock|outcome|undefined|null/)
  }
})

// T4
it('asks the API once, then reads the cart so that its count shows the lines', async () => {
  const api = standInApi()
  api.answers('post', BUY_AGAIN, boughtOf(PHONE))
  api.answers('get', '/api/v1/cart', cartOf([BLACK], 2))
  const known = renderHook(() => useKnownCart())

  const bought = await buyAgain('PK2612-00042')

  expect(bought).toEqual(boughtOf(PHONE))
  expect(api.calls.filter((call) => !call.includes('/csrf'))).toEqual([
    'POST /api/v1/orders/PK2612-00042/buy-again',
    'GET /api/v1/cart',
  ])
  expect(api.sent).toEqual([])
  expect(known.result.current?.cart.units).toBe(2)
})

it('gives the answer when the read of the cart fails after it', async () => {
  const api = standInApi()
  api.answers('post', BUY_AGAIN, boughtOf(PHONE))
  api.refuses('get', '/api/v1/cart', 'service_unavailable', 503)

  await expect(buyAgain('PK2612-00042')).resolves.toEqual(boughtOf(PHONE))
})

it('fails as the API does', async () => {
  const api = standInApi()
  api.refuses('post', BUY_AGAIN, 'order_not_found', 404)

  await expect(buyAgain('PK2612-00042')).rejects.toMatchObject({ code: 'order_not_found' })
  expect(api.calls.filter((call) => call.startsWith('GET /api/v1/cart'))).toEqual([])
})
