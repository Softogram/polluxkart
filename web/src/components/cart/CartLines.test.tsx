// @vitest-environment jsdom
import { act, cleanup, render, renderHook, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useLayoutEffect } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import '@/test/dialog'
import { EMPTY_CART } from '@/lib/cart'
import { askForCart, cartOfPage, forgetCart, useKnownCart } from '@/lib/known-cart'
import { standInApi } from '@/test/api'
import { BLACK, CASE, GONE, cartOf } from '@/test/cart'
import { CartDrawer } from './CartDrawer'
import { CartLines } from './CartLines'

afterEach(() => {
  cleanup()
  forgetCart()
})

const LINE = '/api/v1/cart/items/{sku}'
const lines = () => screen.getAllByRole('listitem')
const summary = () => screen.getByRole('region', { name: 'Summary' }).textContent
const lineOf = (name: string) => within(lines().find((line) => line.textContent.includes(name))!)

describe('the lines', () => {
  it('show what the API says, and add up nothing themselves', () => {
    render(<CartLines cart={cartOf([BLACK, CASE])} />)

    expect(lines()).toHaveLength(2)
    const black = lineOf('Galaxy A56')
    expect(black.getByRole('link').textContent).toBe('Galaxy A56, Black, 128 GB')
    expect(black.getByRole('link').getAttribute('href')).toBe(
      '/p/samsung-galaxy-a56?spec=colour%3ABlack&spec=storage%3A128+GB',
    )
    expect(black.getByText('₹29,999 each')).toBeDefined()
    expect(black.getByText('₹59,998')).toBeDefined()
    expect(
      within(black.getByRole('group', { name: 'Quantity of Galaxy A56' })).getByText('2'),
    ).toBeDefined()
    expect(lineOf('Clear Case').getByRole('link').textContent).toBe('Clear Case')
    // The made-up sums of the answer, and not those of the lines.
    expect(summary()).toBe(
      'Subtotal (3 items)₹60,997Inclusive of all taxes.Delivery is worked out at checkout.Go to checkout',
    )
    expect(screen.getByRole('link', { name: 'Go to checkout' }).getAttribute('href')).toBe(
      '/checkout',
    )
  })

  it('say "1 item" for one', () => {
    render(<CartLines cart={cartOf([CASE], 1, 99900)} />)

    expect(summary()).toContain('Subtotal (1 item)')
  })

  it('show a product that is not sold any more without a price, and let it be removed', () => {
    render(<CartLines cart={cartOf([GONE, BLACK], 2, 5999800)} />)

    const gone = lineOf('Galaxy A17')
    expect(gone.getByText('No longer sold')).toBeDefined()
    expect(gone.queryByText(/₹/)).toBeNull()
    expect(gone.queryByRole('group')).toBeNull()
    expect(gone.getByRole('button', { name: 'Remove Galaxy A17' })).toBeDefined()
  })

  it('have buttons of 44 pixels, each with a name that says which line', () => {
    render(<CartLines cart={cartOf([BLACK])} />)

    const buttons = screen.getAllByRole('button')
    expect(
      buttons.map((button) => button.getAttribute('aria-label') ?? button.textContent),
    ).toEqual(['One fewer Galaxy A56', 'One more Galaxy A56', 'Remove Galaxy A56'])
    for (const button of buttons) expect(button.className).toMatch(/\b(h-11|size-11)\b/)
  })
})

describe('a change', () => {
  it.each([
    ['One more Galaxy A56', 3],
    ['One fewer Galaxy A56', 1],
  ])('"%s" sends one change, and shows the cart of the answer', async (name, quantity) => {
    const api = standInApi()
    api.answers('patch', LINE, cartOf([{ ...BLACK, quantity, amountPaise: 1 }], 9, 7))
    render(<CartLines cart={cartOf([BLACK])} />)

    await userEvent.click(screen.getByRole('button', { name }))

    await vi.waitFor(() => expect(summary()).toContain('Subtotal (9 items)₹0.07'))
    expect(api.calls.filter((call) => call.startsWith('PATCH'))).toEqual([
      'PATCH /api/v1/cart/items/v-black',
    ])
    expect(api.sent).toEqual([{ quantity }])
    expect(lineOf('Galaxy A56').getByText('₹0.01')).toBeDefined()
    expect(screen.getByRole('status').textContent).toBe(`Galaxy A56: ${quantity} in your cart.`)
  })

  it.each([
    [1, 'One fewer Galaxy A56'],
    [10, 'One more Galaxy A56'],
  ])('at %i, "%s" cannot be pressed, and says so', async (quantity, name) => {
    const api = standInApi()
    render(<CartLines cart={cartOf([{ ...BLACK, quantity }])} />)
    const button = screen.getByRole('button', { name })

    await userEvent.click(button)

    expect(button.getAttribute('aria-disabled')).toBe('true')
    expect(api.calls).toEqual([])
  })

  it('keeps the keyboard on the button that was pressed', async () => {
    const api = standInApi()
    api.answers('patch', LINE, cartOf([{ ...BLACK, quantity: 3 }]))
    render(<CartLines cart={cartOf([BLACK])} />)
    const more = screen.getByRole('button', { name: 'One more Galaxy A56' })
    more.focus()

    await userEvent.keyboard('{Enter}')

    await vi.waitFor(() => expect(api.calls.some((call) => call.startsWith('PATCH'))).toBe(true))
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'One more Galaxy A56' }))
  })

  it('takes no second press while the first is on its way', async () => {
    const api = standInApi()
    let answer!: () => void
    const came = new Promise<void>((resolve) => (answer = resolve))
    api.answers('patch', LINE, cartOf([{ ...BLACK, quantity: 3 }]))
    const real = globalThis.fetch
    vi.stubGlobal('fetch', async (request: Request) => {
      if (request.method === 'PATCH') await came
      return real(request)
    })
    render(<CartLines cart={cartOf([BLACK, CASE])} />)

    await userEvent.click(screen.getByRole('button', { name: 'One more Galaxy A56' }))
    await userEvent.click(screen.getByRole('button', { name: 'One more Clear Case' }))
    await userEvent.click(screen.getByRole('button', { name: 'Remove Clear Case' }))
    answer()

    await vi.waitFor(() => expect(screen.getByRole('status').textContent).not.toBe(''))
    expect(api.calls.filter((call) => !call.startsWith('GET'))).toEqual([
      'PATCH /api/v1/cart/items/v-black',
    ])
  })

  it('that is refused says why beside its line, and the cart stays as it was', async () => {
    const api = standInApi()
    api.refuses('patch', LINE, 'not_in_cart', 404)
    render(<CartLines cart={cartOf([BLACK, CASE])} />)

    await userEvent.click(screen.getByRole('button', { name: 'One more Galaxy A56' }))

    await vi.waitFor(() =>
      expect(lineOf('Galaxy A56').getByRole('alert').textContent).toBe(
        'This is not in your cart any more. Please load the page again.',
      ),
    )
    expect(lineOf('Clear Case').queryByRole('alert')).toBeNull()
    expect(summary()).toContain('Subtotal (3 items)₹60,997')
  })
})

describe('removing', () => {
  it('sends one change, shows the cart of the answer, and goes on from the top', async () => {
    const api = standInApi()
    api.answers('delete', LINE, cartOf([CASE], 1, 99900))
    render(<CartLines cart={cartOf([BLACK, CASE])} />)

    await userEvent.click(screen.getByRole('button', { name: 'Remove Galaxy A56' }))

    await vi.waitFor(() => expect(lines()).toHaveLength(1))
    expect(api.calls.filter((call) => call.startsWith('DELETE'))).toEqual([
      'DELETE /api/v1/cart/items/v-black',
    ])
    expect(summary()).toContain('Subtotal (1 item)₹999')
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Your cart' }))
    expect(screen.getByRole('status').textContent).toBe('Galaxy A56 is out of your cart.')
  })

  it('the last one leaves an empty cart that leads to the shop', async () => {
    const api = standInApi()
    api.answers('delete', LINE, EMPTY_CART)
    render(<CartLines cart={cartOf([CASE], 1, 99900)} />)
    const status = screen.getByRole('status')

    await userEvent.click(screen.getByRole('button', { name: 'Remove Clear Case' }))

    await vi.waitFor(() =>
      expect(screen.getByRole('heading', { name: 'Your cart is empty' })).toBeDefined(),
    )
    expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
    // The region that was there before, because a screen reader reads only such a one.
    expect(screen.getByRole('status')).toBe(status)
    expect(status.textContent).toBe('Clear Case is out of your cart.')
  })
})

it('an empty cart says so, and leads to the shop', () => {
  render(<CartLines cart={EMPTY_CART} />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your cart is empty')
  expect(screen.queryByRole('list')).toBeNull()
  expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
})

describe('after the cart from before sign-in joined', () => {
  const ADDED =
    'This was also in your cart from before you signed in, so we added the two together.'

  it('a line that both carts held says that the two were added together', () => {
    render(<CartLines cart={cartOf([{ ...BLACK, mergedQuantity: 2 }, CASE])} />)

    expect(lineOf('Galaxy A56').getByText(ADDED)).toBeDefined()
    expect(lineOf('Clear Case').queryByText(/before you signed in/)).toBeNull()
  })

  it('a line over the limit says what both held together', () => {
    render(<CartLines cart={cartOf([{ ...BLACK, quantity: 10, mergedQuantity: 12 }])} />)

    expect(
      lineOf('Galaxy A56').getByText(
        'This was also in your cart from before you signed in. Together that made 12, and a cart holds at most 10 of one version.',
      ),
    ).toBeDefined()
  })

  it.each([
    [1, '1 older thing did not fit, because a cart holds at most 50 different things.'],
    [3, '3 older things did not fit, because a cart holds at most 50 different things.'],
  ])('with %i versions left out, the cart says so above the lines', (leftOut, said) => {
    render(<CartLines cart={cartOf([BLACK], 3, 6099700, leftOut)} />)

    const note = screen.getByText(said)
    expect(note.compareDocumentPosition(screen.getByRole('list'))).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    )
    expect(screen.getByRole('heading', { name: 'Your cart' }).compareDocumentPosition(note)).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    )
  })

  it('says nothing of the kind when nothing was left out, and leaves no empty paragraph', () => {
    render(<CartLines cart={cartOf([BLACK, GONE])} />)

    expect(screen.queryByText(/did not fit/)).toBeNull()
    expect(screen.queryByText(/before you signed in/)).toBeNull()
    // The status region is empty on purpose, until there is something to announce.
    const paragraphs = [...document.querySelectorAll('p:not([role=status])')]
    expect(paragraphs.filter((paragraph) => !paragraph.textContent.trim())).toEqual([])
  })

  it('the sentences go when the answer of a change has none', async () => {
    const api = standInApi()
    api.answers('patch', LINE, cartOf([{ ...BLACK, quantity: 3 }]))
    render(<CartLines cart={cartOf([{ ...BLACK, mergedQuantity: 2 }], 3, 6099700, 4)} />)
    expect(screen.getByText(ADDED)).toBeDefined()

    await userEvent.click(screen.getByRole('button', { name: 'One more Galaxy A56' }))

    await vi.waitFor(() => expect(screen.queryByText(ADDED)).toBeNull())
    expect(screen.queryByText(/did not fit/)).toBeNull()
  })
})

describe('the notices of price and stock', () => {
  const SEEN = '/api/v1/cart/items/{sku}/price-seen'
  const UP = { ...BLACK, priceChange: 'UP', priceSeenPaise: 2799900 } as const
  const RISE = 'The price went up from ₹27,999 to ₹29,999 since you chose it.'

  it('a higher price shows both prices of the API, and "OK" of 44 pixels', () => {
    render(<CartLines cart={cartOf([UP, CASE])} />)

    const black = lineOf('Galaxy A56')
    expect(black.getByText(RISE)).toBeDefined()
    const ok = black.getByRole('button', { name: 'OK, keep Galaxy A56 at the new price' })
    expect(ok.className).toContain('h-11')
    expect(lineOf('Clear Case').queryByText(/The price went/)).toBeNull()
    expect(lineOf('Clear Case').queryByRole('button', { name: /^OK/ })).toBeNull()
  })

  it('a lower price is told too', () => {
    render(
      <CartLines cart={cartOf([{ ...BLACK, priceChange: 'DOWN', priceSeenPaise: 3199900 }])} />,
    )

    expect(
      lineOf('Galaxy A56').getByText(
        'The price went down from ₹31,999 to ₹29,999 since you chose it.',
      ),
    ).toBeDefined()
  })

  it('"OK" sends the price that the line shows, and the keyboard stays on the line', async () => {
    const api = standInApi()
    api.answers('put', SEEN, cartOf([BLACK, CASE]))
    render(<CartLines cart={cartOf([UP, CASE])} />)

    await userEvent.click(screen.getByRole('button', { name: /^OK/ }))

    await vi.waitFor(() => expect(screen.queryByText(RISE)).toBeNull())
    expect(api.calls.filter((call) => call.startsWith('PUT'))).toEqual([
      'PUT /api/v1/cart/items/v-black/price-seen',
    ])
    expect(api.sent).toEqual([{ priceSeenPaise: 2999900 }])
    expect(document.activeElement?.textContent).toBe('₹29,999 each')
    expect(screen.getByRole('status').textContent).toBe(
      'Galaxy A56 stays in your cart at ₹29,999 each.',
    )
  })

  it('"OK" that is refused says why on its line, and the notice stays', async () => {
    const api = standInApi()
    api.refuses('put', SEEN, 'not_in_cart', 404)
    render(<CartLines cart={cartOf([UP])} />)

    await userEvent.click(screen.getByRole('button', { name: /^OK/ }))

    await vi.waitFor(() =>
      expect(lineOf('Galaxy A56').getByRole('alert').textContent).toBe(
        'This is not in your cart any more. Please load the page again.',
      ),
    )
    expect(screen.getByText(RISE)).toBeDefined()
  })

  it('a line out of stock, and one short of stock, say what to do', () => {
    render(
      <CartLines
        cart={cartOf([
          { ...BLACK, quantity: 3, stock: 'SHORT_OF_STOCK' },
          { ...CASE, stock: 'OUT_OF_STOCK' },
        ])}
      />,
    )

    expect(
      lineOf('Galaxy A56').getByText(
        'We do not have 3 of this in stock just now. Choose fewer, or remove it.',
      ),
    ).toBeDefined()
    expect(
      lineOf('Clear Case').getByText(
        'Out of stock just now. It cannot be ordered until it is back.',
      ),
    ).toBeDefined()
    // It stays where it was, and can be changed and removed.
    expect(lines().map((line) => line.textContent.includes('Clear Case'))).toEqual([false, true])
    expect(lineOf('Clear Case').getByRole('button', { name: 'Remove Clear Case' })).toBeDefined()
  })

  it('a line that is fine says nothing about stock, and nothing above the lines', () => {
    render(<CartLines cart={cartOf([BLACK, CASE])} />)

    expect(screen.queryByText(/stock|changed/)).toBeNull()
    // Not even an empty box, which the grid would give a gap of its own.
    expect(screen.getByRole('heading', { name: 'Your cart' }).nextElementSibling).toBe(
      screen.getByRole('list'),
    )
  })

  it('above the lines, the cart counts what changed', () => {
    render(<CartLines cart={cartOf([UP, { ...CASE, stock: 'OUT_OF_STOCK' }, GONE])} />)

    const note = screen.getByText(
      '3 things in your cart have changed since you chose them. Their lines say how.',
    )
    expect(note.compareDocumentPosition(screen.getByRole('list'))).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    )
  })

  it('when nobody could check the stock, the cart says so once and claims nothing', () => {
    render(
      <CartLines
        cart={cartOf([
          { ...BLACK, stock: 'NOT_CHECKED' },
          { ...CASE, stock: 'NOT_CHECKED' },
        ])}
      />,
    )

    expect(
      screen.getAllByText(
        'We could not check the stock just now, so your cart does not say what is out of stock. Open it again in a moment.',
      ),
    ).toHaveLength(1)
    expect(screen.queryByText(/\bin stock\b/i)).toBeNull()
    for (const name of ['Galaxy A56', 'Clear Case']) {
      expect(lineOf(name).queryByText(/stock/)).toBeNull()
    }
  })

  it('a line says its price, then its stock, then what the merge did', () => {
    render(
      <CartLines
        cart={cartOf([{ ...UP, quantity: 3, stock: 'SHORT_OF_STOCK', mergedQuantity: 3 }])}
      />,
    )

    const said = lines()[0]!.textContent
    const price = said.indexOf('The price went up')
    const stock = said.indexOf('We do not have 3')
    const merge = said.indexOf('This was also in your cart')
    expect(price).toBeGreaterThan(said.indexOf('₹29,999 each'))
    expect(stock).toBeGreaterThan(price)
    expect(merge).toBeGreaterThan(stock)
  })

  it('after a press, a screen reader hears what it did, then only what is new', async () => {
    const api = standInApi()
    const upCase = { ...CASE, priceChange: 'UP', priceSeenPaise: 89900 } as const
    api.answers('patch', LINE, cartOf([{ ...BLACK, quantity: 3, stock: 'SHORT_OF_STOCK' }, upCase]))
    render(<CartLines cart={cartOf([BLACK, upCase])} />)

    await userEvent.click(screen.getByRole('button', { name: 'One more Galaxy A56' }))

    await vi.waitFor(() =>
      expect(screen.getByRole('status').textContent).toBe(
        'Galaxy A56: 3 in your cart. Galaxy A56: We do not have 3 of this in stock just now. Choose fewer, or remove it.',
      ),
    )
  })
})

describe('with the count and the drawer', () => {
  it('shows an answer of the cart that came after the page started, such as one of the drawer', async () => {
    standInApi().answers('get', '/api/v1/cart', cartOf([CASE], 1, 99900))
    render(<CartLines cart={cartOf([BLACK, CASE])} />)

    await act(() => askForCart())

    expect(lines()).toHaveLength(1)
    expect(summary()).toContain('Subtotal (1 item)₹999')
  })

  it('shows the cart of the server first, and not one that the browser knew before', () => {
    act(() => cartOfPage(cartOf([CASE], 1, 99900)))
    const seen: string[] = []
    // It looks before the page tells the count what it shows.
    function Look() {
      useLayoutEffect(() => void seen.push(document.body.textContent))
      return null
    }

    render(
      <>
        <CartLines cart={cartOf([BLACK, CASE])} />
        <Look />
      </>,
    )

    expect(seen[0]).toContain('Galaxy A56')
    expect(lines()).toHaveLength(2)
  })

  it('tells the count what it shows, without a request', () => {
    const api = standInApi()

    render(<CartLines cart={cartOf([BLACK, CASE], 3)} />)

    expect(renderHook(() => useKnownCart()).result.current?.cart.units).toBe(3)
    expect(api.calls).toEqual([])
  })

  it('uses no id that the drawer over it uses too', async () => {
    const api = standInApi()
    api.answers('get', '/api/v1/cart', cartOf([BLACK, CASE]))
    render(
      <>
        <CartDrawer />
        <CartLines cart={cartOf([BLACK, CASE])} />
      </>,
    )

    await userEvent.click(screen.getByRole('button', { name: /^Cart/ }))

    const drawer = screen.getByRole('dialog', { name: 'Your cart' })
    await vi.waitFor(() => expect(within(drawer).getAllByRole('listitem')).toHaveLength(2))
    const ids = [...document.querySelectorAll('[id]')].map(({ id }) => id)
    expect(ids.filter((id) => id.endsWith('price-v-black'))).toHaveLength(2)
    expect(new Set(ids).size).toBe(ids.length)
  })
})
