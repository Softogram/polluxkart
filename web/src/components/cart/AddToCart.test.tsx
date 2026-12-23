// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { cartOf, BLACK } from '@/test/cart'
import { AddToCart } from './AddToCart'

afterEach(cleanup)

const ITEMS = '/api/v1/cart/items'
const button = () => screen.getByRole('button', { name: /Add to cart/ })
const said = () => screen.getByRole('status').textContent

it('adds one of the version, and stays on the page with a link to the cart', async () => {
  const api = standInApi()
  api.answers('post', ITEMS, cartOf([BLACK]))
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} />)

  await userEvent.click(button())

  await vi.waitFor(() => expect(said()).toBe('Added to your cart. Go to your cart'))
  expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([`POST ${ITEMS}`])
  expect(api.sent).toEqual([{ sku: 'v-black', quantity: 1, priceSeenPaise: 2999900 }])
  expect(screen.getByRole('link', { name: 'Go to your cart' }).getAttribute('href')).toBe('/cart')
})

it('is a real button of 44 pixels with the name of the product for a screen reader', () => {
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} name="Galaxy A56" />)

  expect(button().tagName).toBe('BUTTON')
  expect(button().textContent).toBe('Add to cart Galaxy A56')
  expect(button().className).toContain('h-11')
})

it.each([
  ['out_of_stock', 409, 'This is out of stock just now, so it cannot go into your cart.'],
  ['not_on_sale', 409, 'This is not on sale any more, so it cannot go into your cart.'],
  ['quantity_limit', 409, 'Your cart holds at most ten of one product. Please choose fewer.'],
  [
    'cart_full',
    409,
    'Your cart holds as many different products as it can. Please remove one that you no longer want.',
  ],
  ['rate_limited', 429, 'That was a lot in a short time. Please wait a minute and try again.'],
] as const)('says in plain words why %s', async (code, status, sentence) => {
  const api = standInApi()
  api.refuses('post', ITEMS, code, status)
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} />)

  await userEvent.click(button())

  await vi.waitFor(() => expect(said()).toBe(sentence))
  expect(screen.queryByRole('link')).toBeNull()
})

it('says so when the shop does not answer', async () => {
  vi.stubGlobal('fetch', () => Promise.reject(new TypeError('Failed to fetch')))
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} />)

  await userEvent.click(button())

  await vi.waitFor(() =>
    expect(said()).toBe(`We could not reach ${SHOP_NAME}. Check your connection and try again.`),
  )
  vi.unstubAllGlobals()
})

it('sends one request however quickly somebody presses twice', async () => {
  const api = standInApi()
  let answer!: () => void
  const came = new Promise<void>((resolve) => (answer = resolve))
  api.answers('post', ITEMS, cartOf([BLACK]))
  const real = globalThis.fetch
  vi.stubGlobal('fetch', async (request: Request) => {
    if (request.method === 'POST') await came
    return real(request)
  })
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} />)

  await userEvent.click(button())
  expect((button() as HTMLButtonElement).disabled).toBe(true)
  await userEvent.click(button())
  answer()

  await vi.waitFor(() => expect(said()).toContain('Added to your cart.'))
  expect(api.calls.filter((call) => call.startsWith('POST'))).toHaveLength(1)
})

it('stands above what happened, on a page and on a card', () => {
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} />)
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} name="Galaxy A56" isSmall />)

  const [page, card] = screen.getAllByRole('button', { name: /Add to cart/ })
  expect(page!.parentElement!.className).toBe('space-y-1 text-sm')
  expect(card!.parentElement!.className).toBe('space-y-1 text-xs')
  expect(screen.getAllByRole('status').map(({ className }) => className)).toEqual(['', ''])
})

// The button stands beside the price in the row of the bar, and what happened takes a line of its own below them.
it('takes its places in the row of a bar', async () => {
  standInApi().answers('post', ITEMS, cartOf([BLACK]))
  render(<AddToCart sku="v-black" priceSeenPaise={2999900} name="Galaxy A56" isInBar />)

  expect(button().parentElement!.className).toBe('contents text-sm')
  expect(screen.getByRole('status').className).toBe('basis-full')
  await userEvent.click(button())

  await vi.waitFor(() => expect(said()).toBe('Added to your cart. Go to your cart'))
  expect(screen.getByRole('status').firstElementChild!.className).toBe('pt-1 font-medium')
})
