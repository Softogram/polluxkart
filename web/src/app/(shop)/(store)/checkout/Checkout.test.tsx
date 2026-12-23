// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { EMPTY_CART } from '@/lib/cart'
import { chosenIn, type Quote } from '@/lib/checkout'
import { askForCart, forgetCart } from '@/lib/known-cart'
import { openAnew } from '@/lib/open-anew'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { holdBack } from '@/test/held'
import { BLACK, CASE as CASE_IN_CART, cartOf } from '@/test/cart'
import {
  CASE,
  GONE,
  HOME,
  OFFICE,
  PHONE,
  PLACED,
  QUOTE,
  TO_BENGALURU,
  WITH_CASH,
} from '@/test/checkout'
import { Checkout } from './Checkout'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
}))
// A browser that leaves the page; jsdom cannot.
vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn(() => new Promise(() => {})) }))

const CART = cartOf([BLACK, CASE_IN_CART])
const QUOTE_PATH = '/api/v1/checkout/quote'
const ORDERS = '/api/v1/orders'

beforeEach(() => {
  window.history.replaceState(null, '', '/checkout')
  vi.mocked(openAnew).mockClear()
})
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
const placeButton = () => screen.getByRole('button', { name: 'Place order' })
const press = async () =>
  userEvent.click(await screen.findByRole('button', { name: 'Place order' }))
/** The key of each order that the page sent. A quote has none. */
const orderKeys = (api: ReturnType<typeof standInApi>) => api.keys.filter((key) => key !== null)
const ordersSent = (api: ReturnType<typeof standInApi>) =>
  api.calls.filter((call) => call === `POST ${ORDERS}`)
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
        'Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.Total ₹61,111.Place order',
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

    api.answers('post', QUOTE_PATH, WITH_CASH)
    await userEvent.click(screen.getByRole('radio', { name: /12 MG Road/ }))
    const cash = await screen.findByRole('radio', { name: /Cash on Delivery/ })
    expect(cash.closest('label')?.textContent).toContain('Pay the courier when the parcel comes.')
    api.answers('post', QUOTE_PATH, { ...WITH_CASH, paymentMethod: 'CASH_ON_DELIVERY' })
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

  // W2
  it.each([
    [['CASH_ABOVE_LIMIT'], 0, ['Cash on Delivery is for orders up to ₹50,000. Please pay online.']],
    [
      ['CASH_ORDERS_AT_LIMIT'],
      2,
      [
        'You have 2 orders on their way that you pay in cash, which is the most at once. Please pay online, or order again once one has come.',
      ],
    ],
    [
      ['CASH_ORDERS_AT_LIMIT'],
      3,
      [
        'You have 3 orders on their way that you pay in cash, and the most at once is 2. Please pay online, or order again once one has come.',
      ],
    ],
    [
      ['CASH_ABOVE_LIMIT', 'CASH_ORDERS_AT_LIMIT'],
      2,
      [
        'Cash on Delivery is for orders up to ₹50,000. Please pay online.',
        'You have 2 orders on their way that you pay in cash, which is the most at once. Please pay online, or order again once one has come.',
      ],
    ],
  ] as const)(
    'says why cash cannot pay for this order in place of the choice: %s',
    async (refusals, openOrders, sentences) => {
      shop({ ...WITH_CASH, cash: { ...WITH_CASH.cash, refusals: [...refusals], openOrders } })
      open()
      await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

      const pay = within(screen.getByRole('group', { name: 'How you pay' }))
      expect(pay.queryByRole('radio', { name: /Cash on Delivery/ })).toBeNull()
      expect(pay.getAllByRole('paragraph').map((note) => note.textContent)).toEqual(sentences)
      expect(await shown()).not.toContain('Before you can order')
    },
  )

  // W3
  it('keeps Cash on Delivery chosen above a limit, and says why before the order', async () => {
    const refused = {
      ...WITH_CASH,
      paymentMethod: 'CASH_ON_DELIVERY' as const,
      cash: { ...WITH_CASH.cash, refusals: ['CASH_ABOVE_LIMIT' as const] },
      problems: ['CASH_ABOVE_LIMIT' as const],
    }
    shop(refused)
    open([HOME, OFFICE], { pay: 'cash' })

    await vi.waitFor(async () =>
      expect(await shown()).toContain(
        'Before you can orderCash on Delivery is for orders up to ₹50,000. Please choose to pay online.',
      ),
    )
    const pay = within(screen.getByRole('group', { name: 'How you pay' }))
    expect(pay.getByRole('radio', { name: /Cash on Delivery/ })).toHaveProperty('checked', true)
    expect(pay.queryAllByRole('paragraph')).toEqual([])
    expect(placeButton().getAttribute('aria-disabled')).toBe('true')
  })

  // W4
  it('offers no cash and says nothing of limits where the area does not offer cash', async () => {
    shop({ ...QUOTE, cash: { ...QUOTE.cash, refusals: ['CASH_NOT_OFFERED'], openOrders: 2 } })
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    expect(screen.getByRole('group', { name: 'How you pay' }).textContent).toBe(
      'How you payPay onlineWith UPI, a card or net banking, before we pack it.',
    )
  })

  // W5
  it('names a fee for cash before the choice, and charges it as its own line once chosen', async () => {
    const fee = { ...WITH_CASH, cash: { ...WITH_CASH.cash, feePaise: 4900 } }
    const api = shop(fee)
    open()
    const cash = await screen.findByRole('radio', { name: /Cash on Delivery/ })
    expect(cash.closest('label')?.textContent).toContain(
      'Pay the courier when the parcel comes. ₹49 more for paying in cash.',
    )
    expect(await shown()).not.toContain('Cash on Delivery fee')
    api.answers('post', QUOTE_PATH, {
      ...fee,
      paymentMethod: 'CASH_ON_DELIVERY',
      totalPaise: 6116000,
    })

    await userEvent.click(cash)

    await vi.waitFor(async () =>
      expect(await shown()).toContain('DeliveryFreeCash on Delivery fee₹49Total₹61,160'),
    )
    expect(await shown()).toContain('You pay ₹61,160 in cash when the parcel comes.')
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

describe('placing the order', () => {
  // W1, P9, and W11 of #138
  it('sends the address, the way to pay and the total of the quote with one key, says thank you, and opens the page that pays it', async () => {
    const api = shop()
    api.answers('post', ORDERS, PLACED)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await press()

    const thanks = await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    // It takes the place of the checkout, so it takes the focus and is read out.
    expect(document.activeElement).toBe(thanks)
    expect(thanks.closest('[role="status"]')?.textContent).toContain(
      'Your order number is PK2612-00042, and it costs ₹61,111. Your order waits for its payment.',
    )
    // The thank-you stays while the page that pays the order loads, and leads there too (#138).
    expect(screen.getByRole('link', { name: 'Pay now' }).getAttribute('href')).toBe(
      '/orders/PK2612-00042/pay',
    )
    expect(openAnew).toHaveBeenCalledExactlyOnceWith('/orders/PK2612-00042/pay')
    expect(api.sent.at(-1)).toEqual({
      addressId: HOME.id,
      paymentMethod: 'ONLINE',
      expectedTotalPaise: 6111100,
    })
    expect(orderKeys(api)).toHaveLength(1)
    expect(orderKeys(api)[0]).toMatch(/^[0-9a-f-]{36}$/)
    // The new page asks for the cart in its header, so the checkout asks for nothing more.
    expect(api.calls.at(-1)).toBe(`POST ${ORDERS}`)
  })

  // W7
  it('says what a cash order costs at the door', async () => {
    const cash = { ...WITH_CASH, paymentMethod: 'CASH_ON_DELIVERY' as const }
    const api = shop(cash)
    api.answers('post', ORDERS, {
      ...PLACED,
      status: 'CONFIRMED',
      paymentMethod: 'CASH_ON_DELIVERY',
    })
    open([HOME, OFFICE], { pay: 'cash' })
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await press()

    expect(
      (await screen.findByRole('heading', { name: 'Thank you, your order is placed' })).closest(
        '[role="status"]',
      )?.textContent,
    ).toContain('You pay ₹61,111 in cash when the parcel comes.')
    expect(api.sent.at(-1)).toEqual({
      addressId: HOME.id,
      paymentMethod: 'CASH_ON_DELIVERY',
      expectedTotalPaise: 6111100,
    })
    // W11 of #138: nothing to pay now, so the order's confirmation comes next.
    expect(screen.getByRole('link', { name: 'See your order' }).getAttribute('href')).toBe(
      '/orders/PK2612-00042/confirmation',
    )
    expect(openAnew).toHaveBeenCalledExactlyOnceWith('/orders/PK2612-00042/confirmation')
  })

  // W2
  it('cannot be pressed while the quote lists a problem', async () => {
    const api = shop({ ...QUOTE, problems: ['NOT_DELIVERED'] })
    open()
    await screen.findByRole('heading', { name: 'Before you can order' })

    expect(placeButton().getAttribute('aria-disabled')).toBe('true')
    await userEvent.click(placeButton())
    expect(ordersSent(api)).toEqual([])
  })

  // W2
  it('cannot be pressed while a newer quote is on its way', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    const next = holdBack('POST', QUOTE_PATH)

    await userEvent.click(screen.getByRole('radio', { name: /12 MG Road/ }))
    await vi.waitFor(() => expect(next.held()).toBe(1))

    expect(placeButton().getAttribute('aria-disabled')).toBe('true')
    await userEvent.click(placeButton())
    expect(ordersSent(api)).toEqual([])
    next.letGo()
  })

  // W2
  it('sends one order for two presses while the first is on its way', async () => {
    const api = shop()
    api.answers('post', ORDERS, PLACED)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    const order = holdBack('POST', ORDERS)

    await press()
    await vi.waitFor(() => expect(order.held()).toBe(1))
    expect(placeButton().getAttribute('aria-disabled')).toBe('true')
    expect(placeButton().getAttribute('aria-busy')).toBe('true')
    // Busy, and still where the keyboard is: a disabled button would drop the focus.
    expect(document.activeElement).toBe(placeButton())
    await userEvent.click(placeButton())
    order.letGo()

    await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    expect(ordersSent(api)).toHaveLength(1)
  })

  // W3
  it('sends the same key again after a failure, so that a lost answer places one order', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'service_unavailable', 503)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await press()
    const failed = await screen.findByRole('alert')
    expect(failed.textContent).toContain(`${SHOP_NAME} is not available for a moment.`)
    expect(failed.textContent).toContain('request-1')
    expect(openAnew, 'an order that is not placed has no page').not.toHaveBeenCalled()
    api.answers('post', ORDERS, PLACED)
    await userEvent.click(within(failed).getByRole('button', { name: 'Try again' }))

    await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    expect(orderKeys(api)).toHaveLength(2)
    expect(orderKeys(api)[1]).toBe(orderKeys(api)[0])
  })

  // W5
  it('makes a new key for another address after a failure', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'service_unavailable', 503)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    await press()
    await screen.findByRole('alert')

    api.answers('post', QUOTE_PATH, TO_BENGALURU)
    api.answers('post', ORDERS, PLACED)
    await userEvent.click(screen.getByRole('radio', { name: /12 MG Road/ }))
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,222'))
    await press()

    await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    expect(api.sent.at(-1)).toEqual({
      addressId: OFFICE.id,
      paymentMethod: 'ONLINE',
      expectedTotalPaise: 6122200,
    })
    expect(new Set(orderKeys(api)).size).toBe(2)
  })

  // W4
  it('asks for a fresh quote after a changed price, names both totals, and sends the new one with a new key', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'price_changed', 409)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    api.answers('post', QUOTE_PATH, { ...QUOTE, totalPaise: 5911100 })
    await press()

    expect(
      await screen.findByText(
        'The total changed from ₹61,111 to ₹59,111 since you looked. Please check your order and place it again.',
      ),
    ).toBeDefined()
    expect(quoted(api)).toHaveLength(2)
    // The keyboard is still on the button, for the next press.
    expect(placeButton().getAttribute('aria-disabled')).toBeNull()
    expect(document.activeElement).toBe(placeButton())
    api.answers('post', ORDERS, PLACED)
    await press()

    await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    expect(api.sent.at(-1)).toEqual({
      addressId: HOME.id,
      paymentMethod: 'ONLINE',
      expectedTotalPaise: 5911100,
    })
    expect(new Set(orderKeys(api)).size).toBe(2)
  })

  // W6
  it.each([
    [
      'not_enough_stock',
      'Too few are left of something in your order, because others bought it meanwhile. Please look at your order again.',
    ],
    [
      'order_not_ready',
      'Something in your order needs a look first. Please check it on this page.',
    ],
    [
      'cod_not_available',
      'Cash on Delivery is not possible for this order any more. Please choose to pay online.',
    ],
  ] as const)('says so after %s, and asks for a fresh quote', async (code, sentence) => {
    const api = shop()
    api.refuses('post', ORDERS, code, 409)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await press()

    expect((await screen.findByRole('alert')).textContent).toBe(sentence)
    await vi.waitFor(() => expect(quoted(api)).toHaveLength(2))
  })

  // W9
  it('keeps the keyboard on the button that is there after a failure and after trying again', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'service_unavailable', 503)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await press()
    const failed = await screen.findByRole('alert')
    expect(document.activeElement).toBe(within(failed).getByRole('button', { name: 'Try again' }))
    api.refuses('post', ORDERS, 'not_enough_stock', 409)
    await userEvent.keyboard('{Enter}')

    expect((await screen.findByRole('alert')).textContent).toContain('Too few are left')
    await vi.waitFor(() => expect(document.activeElement).toBe(placeButton()))
  })

  // W6
  it('asks to wait while the order is still being placed, and sends the same key again', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'order_being_placed', 409)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await press()
    expect((await screen.findByRole('alert')).textContent).toBe(
      'We are still placing your order. Please wait a moment and try again.',
    )
    await settled()
    expect(quoted(api)).toHaveLength(1)
    api.answers('post', ORDERS, PLACED)
    await press()

    await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    expect(orderKeys(api)[1]).toBe(orderKeys(api)[0])
  })
})

describe('a coupon at checkout', () => {
  const field = () => screen.findByLabelText('Coupon code')
  const couponBox = () => within(screen.getByRole('region', { name: 'Coupon' }))
  /** Of a quote that the API worked out with the code. */
  const withCoupon = (
    outcome: NonNullable<Quote['coupon']>['outcome'],
    more: Partial<Quote> = {},
  ) =>
    ({
      ...QUOTE,
      coupon: { code: 'DIWALI10', outcome, minimumOrderPaise: null },
      ...(outcome === 'APPLIES'
        ? { discountPaise: 50000, totalPaise: 6061100 }
        : { problems: ['COUPON_REFUSED'] as Quote['problems'] }),
      ...more,
    }) satisfies Quote

  async function apply(code: string) {
    await userEvent.type(await field(), code)
    await userEvent.click(screen.getByRole('button', { name: 'Apply' }))
  }

  it('sends the code as typed with the quote, and shows the discount and the total that the API worked out', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    api.answers('post', QUOTE_PATH, withCoupon('APPLIES'))
    await apply(' diwali10 ')

    await vi.waitFor(async () => expect(await shown()).toContain('Discount-₹500'))
    expect(await shown()).toContain('Total₹60,611')
    expect(couponBox().getByRole('status').textContent).toBe('DIWALI10 takes ₹500 off your order.')
    expect(api.sent).toEqual([
      { addressId: HOME.id, paymentMethod: 'ONLINE' },
      { addressId: HOME.id, paymentMethod: 'ONLINE', couponCode: 'diwali10' },
    ])
    // It stays out of the address of the page, so that no link carries it on.
    expect(window.location.search).not.toMatch(/diwali/i)
  })

  it('asks again without the code after "Remove", and the field is empty for another', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    api.answers('post', QUOTE_PATH, withCoupon('APPLIES'))
    await apply('DIWALI10')
    await vi.waitFor(async () => expect(await shown()).toContain('Discount-₹500'))

    api.answers('post', QUOTE_PATH, QUOTE)
    await userEvent.click(couponBox().getByRole('button', { name: 'Remove' }))

    await vi.waitFor(async () => expect(await shown()).not.toContain('Discount'))
    expect(api.sent.at(-1)).toEqual({ addressId: HOME.id, paymentMethod: 'ONLINE' })
    expect(((await field()) as HTMLInputElement).value).toBe('')
  })

  it('says why a code does not work, and the order cannot be placed with it', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    api.answers('post', QUOTE_PATH, withCoupon('USED_UP'))

    await apply('DIWALI10')

    await vi.waitFor(() =>
      expect(couponBox().getByRole('status').textContent).toBe(
        'The coupon DIWALI10 has been used as often as it may be.',
      ),
    )
    expect(await shown()).toContain(
      'The coupon does not work on this order. Please remove it, or choose another one.',
    )
    expect(placeButton().getAttribute('aria-disabled')).toBe('true')
    await userEvent.click(placeButton())
    await settled()
    expect(ordersSent(api)).toEqual([])
  })

  it('names the smallest goods that a coupon is for, as the API sent it', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    api.answers('post', QUOTE_PATH, {
      ...withCoupon('BELOW_MINIMUM'),
      coupon: { code: 'DIWALI10', outcome: 'BELOW_MINIMUM', minimumOrderPaise: 10000000 },
    })

    await apply('DIWALI10')

    await vi.waitFor(() =>
      expect(couponBox().getByRole('status').textContent).toBe(
        'The coupon DIWALI10 is for goods of ₹1,00,000 or more.',
      ),
    )
  })

  it('sends nothing for an empty field, and says what to do', async () => {
    const api = shop()
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))

    await apply('   ')
    await settled()

    expect(screen.getByText('Please type the code first.')).toBeDefined()
    expect(quoted(api)).toHaveLength(1)
  })

  it('places the order with the code that the quote checked, and another coupon is another attempt', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'service_unavailable', 503)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    await press()
    await screen.findByRole('alert')

    api.answers('post', QUOTE_PATH, withCoupon('APPLIES'))
    api.answers('post', ORDERS, { ...PLACED, totalPaise: 6061100 })
    await apply('diwali10')
    await vi.waitFor(async () => expect(await shown()).toContain('Total₹60,611'))
    await press()

    await screen.findByRole('heading', { name: 'Thank you, your order is placed' })
    expect(api.sent.at(-1)).toEqual({
      addressId: HOME.id,
      paymentMethod: 'ONLINE',
      expectedTotalPaise: 6061100,
      couponCode: 'DIWALI10',
    })
    expect(new Set(orderKeys(api)).size).toBe(2)
  })

  it('says so when the coupon stopped working between the quote and the order, and asks for a fresh quote', async () => {
    const api = shop()
    api.refuses('post', ORDERS, 'coupon_refused', 409)
    open()
    await vi.waitFor(async () => expect(await shown()).toContain('₹61,111'))
    api.answers('post', QUOTE_PATH, withCoupon('APPLIES'))
    await apply('DIWALI10')
    await vi.waitFor(async () => expect(await shown()).toContain('Total₹60,611'))

    api.answers('post', QUOTE_PATH, withCoupon('USED_UP'))
    await press()

    expect((await screen.findByRole('alert')).textContent).toBe(
      'This coupon cannot be used on this order any more. Please look at your order again.',
    )
    await vi.waitFor(() =>
      expect(couponBox().getByRole('status').textContent).toBe(
        'The coupon DIWALI10 has been used as often as it may be.',
      ),
    )
  })
})
