// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { forgetWishlist } from '@/lib/known-wishlist'
import { standInApi } from '@/test/api'
import { cartOf } from '@/test/cart'
import { A56, CASE, OLD, wishlistOf } from '@/test/wishlist'
import { WishList } from './WishList'

const ITEMS = '/api/v1/wishlist/items'
const CART_ITEMS = '/api/v1/cart/items'

const wishes = () => screen.getAllByRole('listitem')
const wishOf = (name: string) =>
  wishes().find((wish) => within(wish).queryByRole('heading', { name }))!

beforeEach(forgetWishlist)
afterEach(cleanup)

it('shows each wish with its brand, its name as a link, and the price of today', () => {
  render(<WishList wishlist={wishlistOf([A56, CASE, OLD])} />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your wishlist')
  expect(wishes()).toHaveLength(3)
  const phone = wishOf('Galaxy A56')
  expect(within(phone).getByText('Samsung')).toBeTruthy()
  expect(within(phone).getByRole('link', { name: 'Galaxy A56' }).getAttribute('href')).toBe(
    '/p/samsung-galaxy-a56',
  )
  expect(phone.textContent).toContain('From ₹29,999MRP ₹34,99914% off')
  expect(within(wishOf('Clear Case')).getByText('₹499')).toBeTruthy()
  expect(wishOf('Clear Case').textContent).not.toContain('MRP')
})

it('offers the cart for a product with one version, and its page for one with several', () => {
  render(<WishList wishlist={wishlistOf([A56, CASE])} />)

  expect(
    within(wishOf('Clear Case')).getByRole('button', { name: 'Move to cart Clear Case' }),
  ).toBeTruthy()
  const choose = within(wishOf('Galaxy A56')).getByRole('link', {
    name: 'Choose a version Galaxy A56',
  })
  expect(choose.getAttribute('href')).toBe('/p/samsung-galaxy-a56')
  expect(within(wishOf('Galaxy A56')).queryByRole('button', { name: /Move to cart/ })).toBeNull()
})

it('says that a product is no longer sold, with no price and nothing to buy, and lets it go', () => {
  render(<WishList wishlist={wishlistOf([OLD])} />)

  const old = wishOf('Galaxy A17')
  expect(within(old).getByText('No longer sold')).toBeTruthy()
  expect(old.textContent).not.toContain('₹')
  expect(within(old).queryByRole('button', { name: /Move to cart/ })).toBeNull()
  expect(within(old).queryByRole('link', { name: /Choose a version/ })).toBeNull()
  expect(within(old).getByRole('button', { name: 'Remove Galaxy A17' })).toBeTruthy()
})

it('is empty, and says how to fill it', () => {
  render(<WishList wishlist={wishlistOf([])} />)

  expect(screen.getByRole('heading', { name: 'Your wishlist is empty' })).toBeTruthy()
  expect(screen.getByText('Press the heart on any product to save it here.')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
  expect(screen.queryByRole('list')).toBeNull()
})

it('removes a wish, says so, and gives the keyboard to the heading', async () => {
  const api = standInApi()
  api.answers('delete', `${ITEMS}/{product}`, wishlistOf([CASE]))
  render(<WishList wishlist={wishlistOf([A56, CASE])} />)

  await userEvent.click(screen.getByRole('button', { name: 'Remove Galaxy A56' }))

  await vi.waitFor(() => expect(wishes()).toHaveLength(1))
  expect(api.calls).toContain(`DELETE ${ITEMS}/${A56.product}`)
  expect(screen.getAllByRole('status')[0]!.textContent).toBe(
    'Galaxy A56 is no longer in your wishlist.',
  )
  expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))
})

it('moves a product to the cart at the price on the page, and takes it out of the wishlist', async () => {
  const api = standInApi()
  api.answers('post', CART_ITEMS, cartOf([]))
  api.answers('delete', `${ITEMS}/{product}`, wishlistOf([A56]))
  // On offer, so the price shown and the MRP differ, and the cart learns which one the shopper saw.
  const onOffer = { ...CASE, mrpPaise: 79900, discountPercent: 37 }
  render(<WishList wishlist={wishlistOf([A56, onOffer])} />)

  await userEvent.click(screen.getByRole('button', { name: 'Move to cart Clear Case' }))

  await vi.waitFor(() => expect(wishes()).toHaveLength(1))
  expect(api.sent).toEqual([{ sku: CASE.onlyVersion, quantity: 1, priceSeenPaise: 49900 }])
  expect(api.calls.filter((call) => !call.includes('csrf'))).toEqual([
    `POST ${CART_ITEMS}`,
    `DELETE ${ITEMS}/${CASE.product}`,
  ])
  const news = screen.getAllByRole('status')[0]!
  expect(news.textContent).toBe('Clear Case is in your cart now. Go to your cart')
  expect(within(news).getByRole('link').getAttribute('href')).toBe('/cart')
})

it.each([
  ['out_of_stock', 'This is out of stock just now, so it cannot go into your cart.'],
  ['not_on_sale', 'This is not on sale any more, so it cannot go into your cart.'],
] as const)(
  'keeps the wish and says why when the cart refuses it with %s',
  async (code, sentence) => {
    const api = standInApi()
    api.refuses('post', CART_ITEMS, code, 409)
    render(<WishList wishlist={wishlistOf([CASE])} />)

    await userEvent.click(screen.getByRole('button', { name: 'Move to cart Clear Case' }))

    await vi.waitFor(() =>
      expect(within(wishOf('Clear Case')).getByRole('status').textContent).toBe(sentence),
    )
    expect(wishes()).toHaveLength(1)
    expect(api.calls.some((call) => call.startsWith('DELETE'))).toBe(false)
  },
)

it('says so when the product went into the cart and could not leave the wishlist', async () => {
  const api = standInApi()
  api.answers('post', CART_ITEMS, cartOf([]))
  api.refuses('delete', `${ITEMS}/{product}`, 'internal_error', 500)
  render(<WishList wishlist={wishlistOf([CASE])} />)

  await userEvent.click(screen.getByRole('button', { name: 'Move to cart Clear Case' }))

  await vi.waitFor(() =>
    expect(within(wishOf('Clear Case')).getByRole('status').textContent).toBe(
      'It is in your cart, but we could not take it out of your wishlist. Remove it here. Go to your cart',
    ),
  )
})

it('keeps the wish and says why when it cannot be removed', async () => {
  const api = standInApi()
  api.refuses('delete', `${ITEMS}/{product}`, 'rate_limited', 429)
  render(<WishList wishlist={wishlistOf([A56])} />)

  await userEvent.click(screen.getByRole('button', { name: 'Remove Galaxy A56' }))

  await vi.waitFor(() =>
    expect(within(wishOf('Galaxy A56')).getByRole('status').textContent).toBe(
      'That was a lot in a short time. Please wait a minute and try again.',
    ),
  )
})
