// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { forgetWishlist } from '@/lib/known-wishlist'
import { goTo } from '@/lib/open-anew'
import { askWhoIsHere } from '@/lib/visitor'
import { standInApi } from '@/test/api'
import { A56, CASE, wishlistOf } from '@/test/wishlist'
import { WishlistHeart } from './WishlistHeart'

vi.mock('@/lib/open-anew', () => ({ goTo: vi.fn() }))

const SESSION = '/api/v1/auth/session'
const WISHLIST = '/api/v1/wishlist'
const ITEMS = '/api/v1/wishlist/items'
const KEPT = 'polluxkart.wish-after-sign-in'

const heart = () => screen.getByRole('button', { name: /your wishlist$/ })
const said = () => screen.getByRole('status').textContent
const isFilled = () => heart().querySelector('svg')!.classList.contains('fill-current')

let api: ReturnType<typeof standInApi>

beforeEach(() => {
  forgetWishlist()
  sessionStorage.clear()
  api = standInApi()
  window.history.replaceState({}, '', '/c/phones?page=2')
  vi.mocked(goTo).mockClear()
})
afterEach(cleanup)

async function signedIn() {
  api.answers('get', SESSION, { signedIn: true, name: 'Priya' })
  await act(() => askWhoIsHere())
}

async function stranger() {
  api.answers('get', SESSION, { signedIn: false, name: null })
  await act(() => askWhoIsHere())
}

it('is empty with a name that says it adds, for a product that is not in the wishlist', async () => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([CASE]))

  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)

  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))
  expect(heart().getAttribute('aria-label')).toBe('Add Galaxy A56 to your wishlist')
  expect(heart().hasAttribute('aria-pressed')).toBe(false)
  expect(isFilled()).toBe(false)
  expect(heart().className).toContain('size-11')
})

it('is filled with a name that says it removes, for a product in the wishlist', async () => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([A56]))

  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)

  await vi.waitFor(() =>
    expect(heart().getAttribute('aria-label')).toBe('Remove Galaxy A56 from your wishlist'),
  )
  expect(isFilled()).toBe(true)
})

it('asks once for all the hearts of a page', async () => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([A56]))

  render(
    <>
      <WishlistHeart product={A56.product} name="Galaxy A56" />
      <WishlistHeart product={CASE.product} name="Clear Case" />
    </>,
  )

  await vi.waitFor(() =>
    expect(screen.getByRole('button', { name: /^Remove Galaxy/ })).toBeTruthy(),
  )
  expect(screen.getByRole('button', { name: 'Add Clear Case to your wishlist' })).toBeTruthy()
  expect(api.calls.filter((call) => call.startsWith('GET /api/v1/wishlist'))).toHaveLength(1)
})

it('adds, and tells a screen reader, while the eye sees the heart fill', async () => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([]))
  api.answers('post', ITEMS, wishlistOf([A56]))
  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)
  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))

  await userEvent.click(heart())

  await vi.waitFor(() => expect(said()).toBe('Added to your wishlist.'))
  expect(api.sent).toEqual([{ product: A56.product }])
  expect(isFilled()).toBe(true)
  expect(heart().getAttribute('aria-label')).toBe('Remove Galaxy A56 from your wishlist')
  expect(screen.getByText('Added to your wishlist.').className).toBe('sr-only')
})

it('removes', async () => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([A56]))
  api.answers('delete', `${ITEMS}/{product}`, wishlistOf([]))
  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)
  await vi.waitFor(() => expect(isFilled()).toBe(true))

  await userEvent.click(heart())

  await vi.waitFor(() => expect(said()).toBe('Removed from your wishlist.'))
  expect(api.calls).toContain(`DELETE ${ITEMS}/${A56.product}`)
  expect(isFilled()).toBe(false)
})

it.each([
  [
    'product_not_on_sale',
    409,
    'This product is not on sale any more, so it cannot go into your wishlist.',
  ],
  ['wishlist_full', 409, 'Your wishlist is full. Remove something from it to save this.'],
  ['rate_limited', 429, 'That was a lot in a short time. Please wait a minute and try again.'],
] as const)('says why %s, to the eye too, and stays empty', async (code, status, sentence) => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([]))
  api.refuses('post', ITEMS, code, status)
  render(<WishlistHeart product={A56.product} name="Galaxy A56" isOnCard />)
  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))

  await userEvent.click(heart())

  await vi.waitFor(() => expect(said()).toBe(sentence))
  expect(screen.getByText(sentence).className).toContain('text-destructive')
  expect(isFilled()).toBe(false)
})

it('works when the wishlist could not be read: a press brings the truth', async () => {
  await signedIn()
  api.refuses('get', WISHLIST, 'internal_error', 500)
  api.answers('post', ITEMS, wishlistOf([A56]))
  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)
  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))
  expect(isFilled()).toBe(false)

  await userEvent.click(heart())

  await vi.waitFor(() => expect(isFilled()).toBe(true))
})

it('asks nothing for a stranger, and leads them to sign in with the product kept for afterwards', async () => {
  await stranger()
  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)

  await userEvent.click(heart())

  expect(goTo).toHaveBeenCalledWith('/login?next=%2Fc%2Fphones%3Fpage%3D2')
  expect(api.calls).toEqual([`GET ${SESSION}`])
  const kept = JSON.parse(sessionStorage.getItem(KEPT)!) as { product: string; until: number }
  expect(kept.product).toBe(A56.product)
  // Thirty minutes, give or take the time that the test takes.
  expect(kept.until - Date.now()).toBeGreaterThan(29 * 60 * 1000)
  expect(kept.until - Date.now()).toBeLessThanOrEqual(30 * 60 * 1000)
})

it.each(['unauthenticated', 'account_deleted'] as const)(
  'leads to sign in too when the session ended while the page was open (%s)',
  async (code) => {
    await signedIn()
    api.answers('get', WISHLIST, wishlistOf([]))
    api.refuses('post', ITEMS, code, 401)
    render(<WishlistHeart product={A56.product} name="Galaxy A56" />)
    await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))

    await userEvent.click(heart())

    await vi.waitFor(() =>
      expect(goTo).toHaveBeenCalledWith('/login?next=%2Fc%2Fphones%3Fpage%3D2'),
    )
    expect(sessionStorage.getItem(KEPT)).toContain(A56.product)
  },
)

it('saves the kept product after sign-in, with one request, and says so', async () => {
  sessionStorage.setItem(KEPT, JSON.stringify({ product: A56.product, until: Date.now() + 60_000 }))
  await signedIn()
  api.answers('post', ITEMS, wishlistOf([A56]))

  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)

  await vi.waitFor(() => expect(said()).toBe('Saved to your wishlist.'))
  expect(api.calls.filter((call) => call.includes('wishlist'))).toEqual([`POST ${ITEMS}`])
  expect(api.sent).toEqual([{ product: A56.product }])
  expect(isFilled()).toBe(true)
  expect(sessionStorage.getItem(KEPT)).toBeNull()
})

it('tells only the heart of the kept product that it was saved', async () => {
  sessionStorage.setItem(KEPT, JSON.stringify({ product: A56.product, until: Date.now() + 60_000 }))
  await signedIn()
  api.answers('post', ITEMS, wishlistOf([A56]))

  render(
    <>
      <WishlistHeart product={CASE.product} name="Clear Case" />
      <WishlistHeart product={A56.product} name="Galaxy A56" />
    </>,
  )

  const [cover, phone] = screen.getAllByRole('status')
  await vi.waitFor(() => expect(phone!.textContent).toBe('Saved to your wishlist.'))
  expect(cover!.textContent).toBe('')
  expect(screen.getByRole('button', { name: 'Add Clear Case to your wishlist' })).toBeTruthy()
})

it('says why the kept product could not be saved, and reads the wishlist', async () => {
  sessionStorage.setItem(KEPT, JSON.stringify({ product: A56.product, until: Date.now() + 60_000 }))
  await signedIn()
  api.refuses('post', ITEMS, 'wishlist_full', 409)
  api.answers('get', WISHLIST, wishlistOf([CASE]))

  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)

  await vi.waitFor(() =>
    expect(said()).toBe('Your wishlist is full. Remove something from it to save this.'),
  )
  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))
  expect(isFilled()).toBe(false)
})

it('forgets a kept product after thirty minutes', async () => {
  sessionStorage.setItem(KEPT, JSON.stringify({ product: A56.product, until: Date.now() - 1 }))
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([]))

  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)

  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))
  expect(api.calls.some((call) => call.startsWith('POST'))).toBe(false)
  expect(sessionStorage.getItem(KEPT)).toBeNull()
})

it('sends one request however quickly somebody presses twice', async () => {
  await signedIn()
  api.answers('get', WISHLIST, wishlistOf([]))
  api.answers('post', ITEMS, wishlistOf([A56]))
  render(<WishlistHeart product={A56.product} name="Galaxy A56" />)
  await vi.waitFor(() => expect(api.calls).toContain(`GET ${WISHLIST}`))
  let answer!: () => void
  const came = new Promise<void>((resolve) => (answer = resolve))
  const real = globalThis.fetch
  vi.stubGlobal('fetch', async (request: Request) => {
    if (request.method === 'POST') await came
    return real(request)
  })

  await userEvent.click(heart())
  expect((heart() as HTMLButtonElement).disabled).toBe(true)
  await userEvent.click(heart())
  answer()

  await vi.waitFor(() => expect(said()).toBe('Added to your wishlist.'))
  expect(api.calls.filter((call) => call.startsWith('POST /api/v1/wishlist'))).toHaveLength(1)
})
