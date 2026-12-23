// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { forgetCart } from '@/lib/known-cart'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { boughtOf, CASE, CHARGER, PHONE } from '@/test/buy-again'
import { cartOf } from '@/test/cart'
import { holdBack } from '@/test/held'
import { BuyAgain } from './BuyAgain'

beforeEach(forgetCart)
afterEach(cleanup)

const BUY_AGAIN = '/api/v1/orders/{number}/buy-again'
const PRESSED = '/api/v1/orders/PK2612-00042/buy-again'
const button = () => screen.getByRole('button', { name: 'Buy again' })
const status = () => screen.getByRole('status')
const items = () =>
  within(status())
    .queryAllByRole('listitem')
    .map((item) => item.textContent)
const presses = (calls: readonly string[]) => calls.filter((call) => call === `POST ${PRESSED}`)

const show = () => render(<BuyAgain number="PK2612-00042" />)

/** The stand-in API, with this answer of "Buy again" and an empty cart to read after it. */
function answering(bought = boughtOf(PHONE, CASE)) {
  const api = standInApi()
  api.answers('post', BUY_AGAIN, bought)
  api.answers('get', '/api/v1/cart', cartOf([]))
  return api
}

// P1
it('is a real button, with a place for what happens that is there before anything happens', () => {
  show()

  expect(button().tagName).toBe('BUTTON')
  expect(button().getAttribute('aria-disabled')).toBeNull()
  expect(status().textContent).toBe('')
})

// P2
it('puts the order into the cart, says so and leads to the cart', async () => {
  const api = answering()
  show()

  await userEvent.click(button())

  await vi.waitFor(() =>
    expect(within(status()).getByText(/^Everything from this order/).textContent).toBe(
      "Everything from this order is in your cart, at today's prices.",
    ),
  )
  expect(presses(api.calls)).toEqual([`POST ${PRESSED}`])
  expect(items()).toEqual([])
  const link = within(status()).getByRole('link', { name: 'Go to your cart' })
  expect(link.getAttribute('href')).toBe('/cart')
  expect(link.className).toContain('min-h-11')
})

// P3
it('names every line that did not go in, or went in with fewer in stock, in the order of the order', async () => {
  answering(
    boughtOf({ ...PHONE, fewerInStock: true }, { ...CASE, outcome: 'NOT_ON_SALE' }, CHARGER),
  )
  show()

  await userEvent.click(button())

  await vi.waitFor(() =>
    expect(status().textContent).toContain(
      "2 of 3 products from this order are in your cart, at today's prices.",
    ),
  )
  expect(items()).toEqual([
    'Samsung Galaxy A56, Black, 128 GB: in your cart, but we do not have that many in stock just now.',
    'Spigen Clear Case: no longer on sale.',
  ])
  expect(within(status()).getByRole('link', { name: 'Go to your cart' })).toBeDefined()
})

// P4
it('says that nothing could go in, and offers no way to the cart', async () => {
  answering(boughtOf({ ...PHONE, outcome: 'NOT_ON_SALE' }, { ...CASE, outcome: 'OUT_OF_STOCK' }))
  show()

  await userEvent.click(button())

  await vi.waitFor(() =>
    expect(status().textContent).toContain('Nothing from this order could go into your cart.'),
  )
  expect(items()).toEqual([
    'Samsung Galaxy A56, Black, 128 GB: no longer on sale.',
    'Spigen Clear Case: out of stock just now.',
  ])
  expect(within(status()).queryByRole('link')).toBeNull()
})

// P5
it('sends one request however quickly somebody presses twice, and keeps the focus on the button', async () => {
  const api = answering()
  const held = holdBack('POST', PRESSED)
  show()

  await userEvent.click(button())
  await vi.waitFor(() => expect(button().getAttribute('aria-busy')).toBe('true'))
  expect(button().getAttribute('aria-disabled')).toBe('true')
  expect((button() as HTMLButtonElement).disabled).toBe(false)
  expect(document.activeElement).toBe(button())
  await userEvent.click(button())
  held.letGo()

  await vi.waitFor(() => expect(status().textContent).toContain('Everything from this order'))
  expect(presses(api.calls)).toHaveLength(1)
  expect(button().getAttribute('aria-busy')).toBeNull()
  expect(button().getAttribute('aria-disabled')).toBeNull()
})

// P6
it.each([
  ['order_not_found', 404, 'We could not find this order.'],
  ['unauthenticated', 401, 'Please sign in to go on.'],
  [
    'service_unavailable',
    503,
    `${SHOP_NAME} is not available for a moment. Please try again soon.`,
  ],
] as const)(
  'says in plain words what %s means, and asks again on the next press',
  async (code, number, sentence) => {
    const api = standInApi()
    api.refuses('post', BUY_AGAIN, code, number)
    show()

    await userEvent.click(button())

    await vi.waitFor(() => expect(status().textContent).toBe(sentence))
    expect(within(status()).queryByRole('link')).toBeNull()
    expect(api.calls.filter((call) => call.startsWith('GET /api/v1/cart'))).toEqual([])

    await userEvent.click(button())
    await vi.waitFor(() => expect(presses(api.calls)).toHaveLength(2))
  },
)

it('says so when the shop does not answer', async () => {
  vi.stubGlobal('fetch', () => Promise.reject(new TypeError('Failed to fetch')))
  show()

  await userEvent.click(button())

  await vi.waitFor(() =>
    expect(status().textContent).toBe(
      `We could not reach ${SHOP_NAME}. Check your connection and try again.`,
    ),
  )
  vi.unstubAllGlobals()
})

it('clears what a press said when the next one starts', async () => {
  const api = standInApi()
  api.refuses('post', BUY_AGAIN, 'service_unavailable', 503)
  show()
  await userEvent.click(button())
  await vi.waitFor(() => expect(status().textContent).not.toBe(''))
  api.answers('post', BUY_AGAIN, boughtOf(PHONE))
  api.answers('get', '/api/v1/cart', cartOf([]))
  const held = holdBack('POST', PRESSED)

  await userEvent.click(button())

  await vi.waitFor(() => expect(button().getAttribute('aria-busy')).toBe('true'))
  expect(status().textContent).toBe('')
  held.letGo()
  await vi.waitFor(() => expect(status().textContent).toContain('Everything from this order'))
})
