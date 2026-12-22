// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { EMPTY_CART } from '@/lib/cart'
import { chosenIn, type Quote } from '@/lib/checkout'
import { askForCart, forgetCart } from '@/lib/known-cart'
import { standInApi } from '@/test/api'
import { holdBack } from '@/test/held'
import { BLACK, CASE as CASE_IN_CART, cartOf } from '@/test/cart'
import { CASE, GONE, HOME, OFFICE, PHONE, QUOTE, TO_BENGALURU } from '@/test/checkout'
import { Checkout } from './Checkout'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
}))

const CART = cartOf([BLACK, CASE_IN_CART])
const QUOTE_PATH = '/api/v1/checkout/quote'

beforeEach(() => window.history.replaceState(null, '', '/checkout'))
afterEach(() => {
  cleanup()
  forgetCart()
})

function shop(quote: Quote = QUOTE, cart = CART) {
  const api = standInApi()
  api.answers('get', '/api/v1/cart', cart)
  api.answers('post', QUOTE_PATH, quote)
  return api
}

function open(addresses = [HOME, OFFICE], asked: { address?: string; pay?: string } = {}) {
  render(<Checkout addresses={addresses} chosen={chosenIn(asked, addresses)} />)
}

const total = () => screen.findByRole('region', { name: 'What it costs' })
const shown = async () => (await total()).textContent
const quoted = (api: ReturnType<typeof standInApi>) =>
  api.calls.filter((call) => call === `POST ${QUOTE_PATH}`)
/** Lets every answer that is on its way arrive, where nothing on the page says that it did. */
const settled = () => act(() => new Promise((done) => setTimeout(done, 50)))

describe('the checkout', () => {
  it('shows every amount of the quote as it came, and adds up nothing itself', async () => {
    const api = shop()
    open()

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    expect(await shown()).toBe(
      'What it costs3 items₹60,997DeliveryFreeTotal₹61,111' +
        'Inclusive of GST: CGST ₹4,652.32 and SGST ₹4,652.31.' +
        'Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.Total ₹61,111.',
    )
    const lines = within(screen.getByRole('region', { name: 'What you order' }))
    expect(lines.getAllByRole('listitem')).toHaveLength(2)
    expect(
      lines.getByRole('link', { name: 'Galaxy A56, Black, 128 GB' }).getAttribute('href'),
    ).toBe('/p/samsung-galaxy-a56?spec=colour%3ABlack&spec=storage%3A128+GB')
    expect(lines.getByText('Quantity 2')).toBeDefined()
    expect(lines.getByText('at ₹29,999 each', { exact: false })).toBeDefined()
    expect(lines.getByText('₹59,998')).toBeDefined()
    expect(lines.getByRole('link', { name: 'Change your cart' }).getAttribute('href')).toBe('/cart')
    // First the cart, which merges a cart of before sign-in, then the quote for the default address.
    expect(api.calls).toEqual(['GET /api/v1/cart', 'GET /api/v1/csrf', `POST ${QUOTE_PATH}`])
    expect(api.sent).toEqual([{ addressId: HOME.id, paymentMethod: 'ONLINE' }])
  })

  it('asks the same for a cart of ten lines as for one of two', async () => {
    const api = shop({
      ...QUOTE,
      lines: Array.from({ length: 10 }, (_, n) => ({ ...CASE, sku: `v-${n}` })),
    })
    open()

    await vi.waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(10))
    expect(api.calls).toEqual(['GET /api/v1/cart', 'GET /api/v1/csrf', `POST ${QUOTE_PATH}`])
  })

  it('says IGST for another state, with the days of that state', async () => {
    shop(TO_BENGALURU)
    open([HOME, OFFICE], { address: OFFICE.id })

    await vi.waitFor(async () =>
      expect(await shown()).toContain('Inclusive of GST: IGST ₹9,304.63.'),
    )
    expect(await shown()).not.toContain('CGST')
    expect(await shown()).toContain('Delivery to Bengaluru, Karnataka in 4 to 6 days.')
    expect(screen.getByRole('radio', { name: /12 MG Road/ })).toHaveProperty('checked', true)
  })

  it('shows a delivery fee and a discount when the quote has them', async () => {
    shop({ ...QUOTE, discountPaise: 50000, delivery: { ...QUOTE.delivery, feePaise: 4900 } })
    open()

    await vi.waitFor(async () => expect(await shown()).toContain('Discount-₹500'))
    expect(await shown()).toContain('Delivery₹49')
    expect(await shown()).not.toContain('Free')
  })

  it('says under the delivery line from which value delivery is free, as the quote has it', async () => {
    const delivery = { ...QUOTE.delivery, feePaise: 4900, freeFromPaise: 15000000 }
    shop({ ...QUOTE, delivery, totalPaise: 6116000 })
    open()

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,160'))
    // A part of the list of sums, under the delivery line, so that a screen reader reads it with that line.
    expect(
      within(await total())
        .getAllByRole('definition')
        .map((part) => part.textContent),
    ).toEqual(['₹60,997', '₹49', 'Free delivery on orders of ₹1,50,000 or more.', '₹61,160'])
    expect(await shown()).toContain(
      'Delivery₹49Free delivery on orders of ₹1,50,000 or more.Total₹61,160',
    )
  })

  it('says it too where the order is delivered free because of its value', async () => {
    shop({ ...QUOTE, delivery: { ...QUOTE.delivery, freeFromPaise: 5000000 } })
    open()

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    expect(await shown()).toContain(
      'DeliveryFreeFree delivery on orders of ₹50,000 or more.Total₹61,111',
    )
  })

  it('asks again for another address, and keeps the choice in the address of the page', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    api.answers('post', QUOTE_PATH, TO_BENGALURU)
    await userEvent.click(screen.getByRole('radio', { name: /12 MG Road/ }))

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,222'))
    expect(api.sent.at(-1)).toEqual({ addressId: OFFICE.id, paymentMethod: 'ONLINE' })
    expect(window.location.pathname + window.location.search).toBe(`/checkout?address=${OFFICE.id}`)
    expect(quoted(api)).toHaveLength(2)
  })

  it('offers Cash on Delivery only where the quote says so, and keeps that choice too', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    expect(
      screen.getAllByRole('radio', { name: /pay/i }).map((radio) => radio.getAttribute('value')),
    ).toEqual(['ONLINE'])

    api.answers('post', QUOTE_PATH, { ...QUOTE, cashOnDelivery: true })
    await userEvent.click(screen.getByRole('radio', { name: /12 MG Road/ }))
    const cash = await screen.findByRole('radio', { name: /Cash on Delivery/ })
    api.answers('post', QUOTE_PATH, {
      ...QUOTE,
      cashOnDelivery: true,
      paymentMethod: 'CASH_ON_DELIVERY',
    })
    await userEvent.click(cash)

    await vi.waitFor(async () =>
      expect(await shown()).toContain('You pay ₹61,111 in cash when the parcel comes.'),
    )
    expect(api.sent.at(-1)).toEqual({ addressId: OFFICE.id, paymentMethod: 'CASH_ON_DELIVERY' })
    expect(window.location.search).toBe(`?address=${OFFICE.id}&pay=cash`)
  })

  it('keeps Cash on Delivery in sight while it is chosen where it is not offered, and says why it cannot be', async () => {
    shop({ ...QUOTE, paymentMethod: 'CASH_ON_DELIVERY', problems: ['CASH_NOT_OFFERED'] })
    open([HOME, OFFICE], { pay: 'cash' })

    await vi.waitFor(async () =>
      expect(await shown()).toContain(
        'Cash on Delivery is not offered at this address. Please choose to pay online.',
      ),
    )
    expect(screen.getByRole('radio', { name: /Cash on Delivery/ })).toHaveProperty('checked', true)
    expect(await shown()).not.toContain('in cash when the parcel comes')
  })

  it('says what stops the order, with the way to put each right', async () => {
    shop({
      ...QUOTE,
      lines: [PHONE, GONE, { ...CASE, stock: 'SHORT_OF_STOCK', quantity: 3 }],
      delivery: {
        ...QUOTE.delivery,
        outcome: 'NOT_DELIVERED',
        state: 'KARNATAKA',
        fewestDays: null,
        mostDays: null,
      },
      problems: ['LINES_TO_CHANGE', 'STATE_DOES_NOT_FIT', 'NOT_DELIVERED'],
    })
    open()

    const before = await screen.findByRole('heading', { name: 'Before you can order' })
    const notes = within(before.parentElement!)
    expect(notes.getAllByRole('listitem').map((note) => note.textContent)).toEqual([
      'Some things in your cart cannot be ordered as they are.Change your cart',
      'The pincode 226001 is in Karnataka, but the address says Uttar Pradesh.Correct the address',
      'We do not deliver to Lucknow yet. Please choose another address.',
    ])
    expect(notes.getByRole('link', { name: 'Change your cart' }).getAttribute('href')).toBe('/cart')
    expect(notes.getByRole('link', { name: 'Correct the address' }).getAttribute('href')).toBe(
      `/account/addresses/${HOME.id}?for=checkout`,
    )
    expect(screen.getByText('No longer sold. Please remove it from your cart.')).toBeDefined()
    expect(
      screen.getByText(
        'We do not have 3 of this in stock just now. Please choose fewer in your cart.',
      ),
    ).toBeDefined()
    expect(await shown()).not.toContain('Delivery to')
  })

  it('asks again when a press in the drawer changed the cart', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    api.answers('get', '/api/v1/cart', cartOf([{ ...BLACK, quantity: 3 }, CASE_IN_CART], 4))
    api.answers('post', QUOTE_PATH, { ...QUOTE, totalPaise: 9999900 })
    await act(() => askForCart())

    await vi.waitFor(async () => expect(await shown()).toContain('₹99,999'))
    expect(quoted(api)).toHaveLength(2)
  })

  it('asks once for two answers of the same cart, such as those of the header and of the page', async () => {
    const api = shop()
    open()
    await act(() => askForCart())

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    expect(api.calls.filter((call) => call === 'GET /api/v1/cart')).toHaveLength(2)
    expect(quoted(api)).toHaveLength(1)
  })

  it('asks no new quote when the drawer reads the same cart again', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await act(() => askForCart())
    await settled()

    expect(api.calls.filter((call) => call === 'GET /api/v1/cart')).toHaveLength(2)
    expect(quoted(api)).toHaveLength(1)
  })

  it('shows the quote of the last choice, also when the answer to an earlier one comes back after it', async () => {
    const api = standInApi()
    api.answers('get', '/api/v1/cart', CART)
    // The stand-in notes the body of a question before it answers.
    api.answers('post', QUOTE_PATH, () =>
      (api.sent.at(-1) as { addressId: string }).addressId === OFFICE.id ? TO_BENGALURU : QUOTE,
    )
    const toHome = holdBack('POST', QUOTE_PATH)
    open()
    await vi.waitFor(() => expect(toHome.held()).toBe(1))

    await userEvent.click(screen.getByRole('radio', { name: /12 MG Road/ }))
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,222'))
    toHome.letGo()
    await vi.waitFor(() => expect(quoted(api)).toHaveLength(2))
    await settled()

    expect(await shown()).toContain('₹61,222')
    expect(await shown()).not.toContain('₹61,111')
  })
})

describe('the states of the checkout', () => {
  it('shows boxes while the cart is on its way', () => {
    shop()
    open()

    expect(screen.getByRole('status').textContent).toBe('Loading your checkout')
  })

  it('says when the cart is empty, and asks for no quote', async () => {
    const api = shop(QUOTE, EMPTY_CART)
    open()

    expect((await screen.findByRole('heading', { level: 2 })).textContent).toBe(
      'Your cart is empty',
    )
    expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
    expect(api.calls).toEqual(['GET /api/v1/cart'])
  })

  it('says when the quote finds the cart empty, such as after another tab emptied it', async () => {
    shop({ ...QUOTE, lines: [], units: 0, problems: ['EMPTY_CART'] })
    open()

    expect(
      await screen.findByRole('heading', { level: 2, name: 'Your cart is empty' }),
    ).toBeDefined()
    expect(screen.queryByRole('radio')).toBeNull()
  })

  it('leads to a new address when the book has none', async () => {
    const api = shop()
    open([])

    expect((await screen.findByRole('heading', { level: 2 })).textContent).toBe(
      'Where shall we deliver?',
    )
    expect(screen.getByRole('link', { name: 'Add an address' }).getAttribute('href')).toBe(
      '/account/addresses/new?for=checkout',
    )
    expect(api.calls).toEqual(['GET /api/v1/cart'])
  })

  it('says so when the quote does not come, and tries again', async () => {
    const api = shop()
    api.refuses('post', QUOTE_PATH, 'internal_error', 500)
    open()

    const costs = within(await total())
    expect(
      await costs.findByText('Something went wrong on our side. Please try again in a moment.'),
    ).toBeDefined()
    expect(costs.getByText('request-1')).toBeDefined()

    api.answers('post', QUOTE_PATH, QUOTE)
    await userEvent.click(costs.getByRole('button', { name: 'Try again' }))

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
  })

  it('says so when the address is gone from the book', async () => {
    const api = shop()
    api.refuses('post', QUOTE_PATH, 'delivery_address_not_found', 404)
    open()

    expect(
      await screen.findByText(
        'This address is not in your address book any more. Please choose another one, or add it again.',
      ),
    ).toBeDefined()
  })

  it('says so when the cart does not come, and tries again', async () => {
    const api = standInApi()
    api.refuses('get', '/api/v1/cart', 'internal_error', 500)
    open()

    expect((await screen.findByRole('heading', { level: 2 })).textContent).toBe('That did not work')
    api.answers('get', '/api/v1/cart', CART)
    api.answers('post', QUOTE_PATH, QUOTE)
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
  })
})
