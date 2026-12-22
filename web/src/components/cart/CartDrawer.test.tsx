// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import '@/test/dialog'
import { EMPTY_CART, type Cart } from '@/lib/cart'
import { forgetCart } from '@/lib/known-cart'
import { standInApi } from '@/test/api'
import { BLACK, CASE, cartOf } from '@/test/cart'
import { holdBack } from '@/test/held'
import { AddToCart } from './AddToCart'
import { CartDrawer } from './CartDrawer'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(() => {
  cleanup()
  forgetCart()
})

const CART = '/api/v1/cart'
const READ = 'GET /api/v1/cart'
const LINE = '/api/v1/cart/items/{sku}'

/** A stand-in API whose cart holds this, and the header with its cart button. */
function headerWith(cart: Cart | null) {
  const api = standInApi()
  if (cart !== null) api.answers('get', CART, cart)
  render(<CartDrawer />)
  return api
}

const button = () => screen.getByRole('button', { name: /^Cart/ })
const drawer = () => screen.queryByRole('dialog', { name: 'Your cart' })
const reads = (api: { calls: readonly string[] }) => api.calls.filter((call) => call === READ)
/** The number beside the button. */
const count = () => button().parentElement!.querySelector(':scope > span')
/** What a dialog gives the focus to when it opens: the first thing inside that can take it. */
const firstFocus = () =>
  drawer()!.querySelector('a[href], button:not([disabled]), input, select, textarea, [tabindex]')

/** Opens the drawer as a shopper does, and waits until its content has arrived. */
async function open() {
  await userEvent.click(button())
  await screen.findByRole('dialog', { name: 'Your cart' })
}

describe('the count', () => {
  it('asks for the cart once when the page starts, and for nothing else', async () => {
    const api = headerWith(cartOf([BLACK], 2))

    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe('Cart, 2 items'))
    expect(api.calls).toEqual([READ])
  })

  it.each([
    [1, '1', 'Cart, 1 item'],
    [3, '3', 'Cart, 3 items'],
    [9, '9', 'Cart, 9 items'],
    [12, '9+', 'Cart, 12 items'],
  ])('with %i things shows %s on the icon, and is named "%s"', async (units, shown, name) => {
    headerWith(cartOf([BLACK], units))

    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe(name))
    expect(count()!.textContent).toBe(shown)
    // The name holds what the button shows, for those who press a button by saying what it shows.
    expect(button().textContent).toBe('Cart')
    expect(name.startsWith('Cart,')).toBe(true)
  })

  it('shows no number for an empty cart, and is named "Cart"', async () => {
    const api = headerWith(EMPTY_CART)

    await vi.waitFor(() => expect(reads(api)).toHaveLength(1))
    await act(() => Promise.resolve())
    expect(button().getAttribute('aria-label')).toBe('Cart')
    expect(button().textContent).toBe('Cart')
    expect(count()).toBeNull()
  })

  it.each([
    ['refuses', () => standInApi().refuses('get', CART, 'service_unavailable', 503)],
    [
      'cannot be reached',
      () => vi.stubGlobal('fetch', () => Promise.reject(new TypeError('Failed to fetch'))),
    ],
  ])('says nothing when the API %s', async (_, failing) => {
    failing()
    const asked = vi.fn()
    const fetch = globalThis.fetch
    vi.stubGlobal('fetch', async (request: Request) => {
      asked(new URL(request.url).pathname)
      return fetch(request)
    })
    const failed = vi.fn()
    window.addEventListener('unhandledrejection', failed)

    const { container } = render(<CartDrawer />)

    await vi.waitFor(() => expect(asked).toHaveBeenCalledWith(CART))
    await new Promise((resolve) => setTimeout(resolve, 20))
    window.removeEventListener('unhandledrejection', failed)
    expect(failed).not.toHaveBeenCalled()
    expect(button().getAttribute('aria-label')).toBe('Cart')
    expect(count()).toBeNull()
    expect(container.querySelector('[role=alert]')).toBeNull()
  })

  it('is no status region, so a screen reader does not read it out on every page', async () => {
    headerWith(cartOf([BLACK], 3))
    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe('Cart, 3 items'))

    for (let around: Element | null = button(); around; around = around.parentElement) {
      expect(around.getAttribute('role')).not.toBe('status')
      expect(around.getAttribute('aria-live')).toBeNull()
    }
    expect(button().querySelector('[role], [aria-live]')).toBeNull()
    // The name says the number, so a screen reader does not hear it twice.
    expect(count()!.getAttribute('aria-hidden')).toBe('true')
    expect(count()!.className).toContain('pointer-events-none')
  })

  it('follows "Add to cart" on the same page, without asking again', async () => {
    const api = standInApi()
    api.answers('get', CART, cartOf([CASE], 1))
    api.answers('post', '/api/v1/cart/items', cartOf([BLACK, CASE], 4))
    render(
      <>
        <CartDrawer />
        <AddToCart sku="v-black" priceSeenPaise={2999900} />
      </>,
    )
    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe('Cart, 1 item'))

    await userEvent.click(screen.getByRole('button', { name: 'Add to cart' }))

    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe('Cart, 4 items'))
    expect(reads(api)).toHaveLength(1)
  })

  it('asks again when the back button shows the page as it was, and only then', async () => {
    const api = headerWith(cartOf([BLACK], 2))
    await vi.waitFor(() => expect(reads(api)).toHaveLength(1))

    window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: true }))
    await vi.waitFor(() => expect(reads(api)).toHaveLength(2))

    // A page that the browser loads anew starts the header anew, which asks by itself.
    window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: false }))
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(reads(api)).toHaveLength(2)
  })
})

describe('the drawer', () => {
  it('opens from the button, and asks for the cart anew', async () => {
    const api = headerWith(cartOf([BLACK], 2))
    await vi.waitFor(() => expect(reads(api)).toHaveLength(1))
    expect(drawer()).toBeNull()

    await open()

    await vi.waitFor(() => expect(reads(api)).toHaveLength(2))
    expect(within(drawer()!).getByRole('heading', { level: 2, name: 'Your cart' })).toBeDefined()
  })

  it('gives the focus first to "Close" when it opens, also once the lines are there', async () => {
    headerWith(cartOf([BLACK, CASE]))

    await userEvent.click(button())

    expect(firstFocus()).toBe(within(drawer()!).getByRole('button', { name: 'Close' }))
    await within(drawer()!).findAllByRole('listitem')
    expect(firstFocus()).toBe(within(drawer()!).getByRole('button', { name: 'Close' }))
  })

  it('shows boxes while no cart is known yet, and then the cart', async () => {
    const api = standInApi()
    api.answers('get', CART, cartOf([BLACK], 2))
    const reading = holdBack('GET', CART, { onlyTheFirst: false })
    render(<CartDrawer />)

    await open()

    expect((await within(drawer()!).findByRole('status')).textContent).toBe('Loading your cart')
    reading.letGo()
    expect(await within(drawer()!).findByRole('listitem')).toBeDefined()
    expect(within(drawer()!).queryByText('Loading your cart')).toBeNull()
  })

  it('says why when no cart could be read, and "Try again" asks again', async () => {
    const api = standInApi()
    api.refuses('get', CART, 'service_unavailable', 503)
    render(<CartDrawer />)
    await vi.waitFor(() => expect(reads(api)).toHaveLength(1))

    await open()

    const failed = await within(drawer()!).findByRole('alert')
    expect(failed.textContent).toContain('That did not work')
    expect(failed.textContent).toContain('Reference: request-1')
    expect(within(failed).getByText(/^[A-Z][^_]*\.$/)).toBeDefined()

    api.answers('get', CART, cartOf([BLACK], 2))
    await userEvent.click(within(failed).getByRole('button', { name: 'Try again' }))

    expect(await within(drawer()!).findByRole('listitem')).toBeDefined()
    expect(reads(api)).toHaveLength(3)
    expect(within(drawer()!).queryByRole('alert')).toBeNull()
  })

  it('opened again after a failure, shows boxes and not the old reason while it asks', async () => {
    const api = standInApi()
    api.refuses('get', CART, 'service_unavailable', 503)
    render(<CartDrawer />)
    await open()
    await within(drawer()!).findByRole('alert')
    await userEvent.click(within(drawer()!).getByRole('button', { name: 'Close' }))
    api.answers('get', CART, cartOf([BLACK], 2))
    const again = holdBack('GET', CART)

    await open()

    expect((await within(drawer()!).findByRole('status')).textContent).toBe('Loading your cart')
    expect(within(drawer()!).queryByRole('alert')).toBeNull()
    again.letGo()
    expect(await within(drawer()!).findByRole('listitem')).toBeDefined()
  })

  it('shows the cart that it knows, when the read on opening fails', async () => {
    const api = headerWith(cartOf([BLACK], 2))
    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe('Cart, 2 items'))
    api.refuses('get', CART, 'service_unavailable', 503)

    await open()

    expect(await within(drawer()!).findByRole('listitem')).toBeDefined()
    await vi.waitFor(() => expect(reads(api)).toHaveLength(2))
    expect(within(drawer()!).queryByRole('alert')).toBeNull()
  })

  it('says when the cart is empty, and leads to the shop', async () => {
    headerWith(EMPTY_CART)

    await open()

    const inside = within(drawer()!)
    expect(await inside.findByRole('heading', { name: 'Your cart is empty' })).toBeDefined()
    expect(inside.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
  })

  it('shows the sum and the ways to the checkout and the cart first, then the sentences and the lines', async () => {
    const up = { ...BLACK, priceChange: 'UP', priceSeenPaise: 2799900 } as const
    const short = { ...CASE, quantity: 3, stock: 'SHORT_OF_STOCK' } as const
    headerWith(cartOf([up, short], 5, 6299700, 2))

    await open()

    const inside = within(drawer()!)
    const summary = await inside.findByRole('region', { name: 'Summary' })
    // The sums of the answer, and not those of the lines.
    expect(summary.textContent).toBe(
      'Subtotal (5 items)₹62,997Inclusive of all taxes.Delivery is worked out at checkout.Go to checkoutView cart',
    )
    expect(within(summary).getByRole('heading', { level: 3 })).toBeDefined()
    expect(inside.getByRole('link', { name: 'Go to checkout' }).getAttribute('href')).toBe(
      '/checkout',
    )
    expect(inside.getByRole('link', { name: 'View cart' }).getAttribute('href')).toBe('/cart')
    const notes = [
      inside.getByText(
        '2 older things did not fit, because a cart holds at most 50 different things.',
      ),
      inside.getByText(
        '2 things in your cart have changed since you chose them. Their lines say how.',
      ),
    ]
    const list = inside.getByRole('list')
    for (const note of notes) {
      expect(summary.compareDocumentPosition(note)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
      expect(note.compareDocumentPosition(list)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
    }
    const [black, clear] = within(list).getAllByRole('listitem')
    expect(within(black!).getByRole('link').textContent).toBe('Galaxy A56, Black, 128 GB')
    // A smaller photo than on the page of the cart, for the narrow drawer.
    expect(black!.querySelector('img')!.getAttribute('sizes')).toBe('64px')
    expect(black!.textContent).toContain(
      'The price went up from ₹27,999 to ₹29,999 since you chose it.',
    )
    expect(
      within(black!).getByRole('button', { name: 'OK, keep Galaxy A56 at the new price' }),
    ).toBeDefined()
    expect(clear!.textContent).toContain(
      'We do not have 3 of this in stock just now. Choose fewer, or remove it.',
    )
    expect(within(clear!).getByRole('group', { name: 'Quantity of Clear Case' }).textContent).toBe(
      '3',
    )
  })

  it('has buttons of 44 pixels, each with a name that says which line', async () => {
    headerWith(cartOf([BLACK]))

    await open()

    await within(drawer()!).findByRole('listitem')
    const buttons = within(drawer()!).getAllByRole('button')
    expect(buttons.map((each) => each.getAttribute('aria-label') ?? each.textContent)).toEqual([
      'Close',
      'One fewer Galaxy A56',
      'One more Galaxy A56',
      'Remove Galaxy A56',
    ])
    for (const each of buttons) expect(each.className).toMatch(/\b(h-11|size-11)\b/)
  })

  it('sends plus, and the line, the count and a screen reader follow its answer', async () => {
    const api = headerWith(cartOf([BLACK], 2))
    api.answers('patch', LINE, cartOf([{ ...BLACK, quantity: 3, amountPaise: 8999700 }], 3))
    await open()
    const more = await within(drawer()!).findByRole('button', { name: 'One more Galaxy A56' })
    more.focus()

    await userEvent.keyboard('{Enter}')

    await vi.waitFor(() => expect(button().getAttribute('aria-label')).toBe('Cart, 3 items'))
    expect(api.calls.filter((call) => !call.startsWith('GET'))).toEqual([
      'PATCH /api/v1/cart/items/v-black',
    ])
    expect(api.sent).toEqual([{ quantity: 3 }])
    expect(within(drawer()!).getByText('₹89,997')).toBeDefined()
    expect(within(drawer()!).getByRole('status').textContent).toBe('Galaxy A56: 3 in your cart.')
    expect(document.activeElement).toBe(
      within(drawer()!).getByRole('button', { name: 'One more Galaxy A56' }),
    )
  })

  it('takes the last line out, says so, and goes on from its title', async () => {
    const api = headerWith(cartOf([CASE], 1, 99900))
    api.answers('delete', LINE, EMPTY_CART)
    await open()
    const status = within(drawer()!).getByRole('status')

    await userEvent.click(
      await within(drawer()!).findByRole('button', { name: 'Remove Clear Case' }),
    )

    expect(
      await within(drawer()!).findByRole('heading', { name: 'Your cart is empty' }),
    ).toBeDefined()
    expect(api.calls.filter((call) => call.startsWith('DELETE'))).toEqual([
      'DELETE /api/v1/cart/items/v-case',
    ])
    expect(document.activeElement).toBe(
      within(drawer()!).getByRole('heading', { level: 2, name: 'Your cart' }),
    )
    expect(button().getAttribute('aria-label')).toBe('Cart')
    // The region that was there before, so a screen reader reads it.
    expect(within(drawer()!).getByRole('status')).toBe(status)
    expect(status.textContent).toBe('Clear Case is out of your cart.')

    // Once the keyboard goes on, the title is no stop of it any more, so it never takes the focus first.
    await userEvent.tab()
    expect(firstFocus()).toBe(within(drawer()!).getByRole('button', { name: 'Close' }))
  })

  it('"OK" sends the price of the line, and the keyboard goes on from that price', async () => {
    const api = headerWith(cartOf([{ ...BLACK, priceChange: 'UP', priceSeenPaise: 2799900 }]))
    api.answers('put', '/api/v1/cart/items/{sku}/price-seen', cartOf([BLACK]))
    await open()

    await userEvent.click(await within(drawer()!).findByRole('button', { name: /^OK/ }))

    await vi.waitFor(() => expect(within(drawer()!).queryByText(/The price went up/)).toBeNull())
    expect(api.sent).toEqual([{ priceSeenPaise: 2999900 }])
    expect(document.activeElement?.textContent).toBe('₹29,999 each')
    expect(drawer()!.contains(document.activeElement)).toBe(true)

    await userEvent.tab()
    expect(drawer()!.querySelector('[tabindex]')).toBeNull()
  })

  it('says on its line why a press was refused, and the cart stays as it was', async () => {
    const api = headerWith(cartOf([BLACK, CASE]))
    api.refuses('patch', LINE, 'not_in_cart', 404)
    await open()

    await userEvent.click(
      await within(drawer()!).findByRole('button', { name: 'One more Clear Case' }),
    )

    const [black, clear] = within(drawer()!).getAllByRole('listitem')
    await vi.waitFor(() =>
      expect(within(clear!).getByRole('alert').textContent).toBe(
        'This is not in your cart any more. Please load the page again.',
      ),
    )
    expect(within(black!).queryByRole('alert')).toBeNull()
    expect(button().getAttribute('aria-label')).toBe('Cart, 3 items')
  })

  it('closes when a link in it is followed, because the header stays on the next page', async () => {
    headerWith(cartOf([BLACK]))
    await open()

    fireEvent.click(await within(drawer()!).findByRole('link', { name: /^Galaxy A56/ }))

    expect(drawer()).toBeNull()
  })

  it('has nothing of the cart in it before it is opened, only a way to the cart page', async () => {
    const api = headerWith(cartOf([BLACK, CASE]))
    await vi.waitFor(() => expect(reads(api)).toHaveLength(1))

    const closed = within(document.querySelector('dialog')!)
    expect(closed.getByRole('link', { name: 'View cart', hidden: true }).getAttribute('href')).toBe(
      '/cart',
    )
    expect(closed.getByText('Your cart opens here with JavaScript.')).toBeDefined()
    expect(closed.queryByRole('listitem', { hidden: true })).toBeNull()
    expect(closed.queryByText(/Subtotal/)).toBeNull()
  })
})
