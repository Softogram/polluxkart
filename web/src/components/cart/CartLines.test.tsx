// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { EMPTY_CART } from '@/lib/cart'
import { standInApi } from '@/test/api'
import { BLACK, CASE, GONE, cartOf } from '@/test/cart'
import { CartLines } from './CartLines'

afterEach(cleanup)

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
      'Subtotal (3 items)₹60,997Inclusive of all taxes.Delivery is worked out at checkout.',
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

    await userEvent.click(screen.getByRole('button', { name: 'Remove Clear Case' }))

    await vi.waitFor(() =>
      expect(screen.getByRole('heading', { name: 'Your cart is empty' })).toBeDefined(),
    )
    expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
  })
})

it('an empty cart says so, and leads to the shop', () => {
  render(<CartLines cart={EMPTY_CART} />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your cart is empty')
  expect(screen.queryByRole('list')).toBeNull()
  expect(screen.getByRole('link', { name: 'Go shopping' }).getAttribute('href')).toBe('/')
})
