// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { hydrateRoot } from 'react-dom/client'
import { renderToString } from 'react-dom/server'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { BottomBars, PAGE_BAR } from '@/components/store/BottomBars'
import { forgetCart, useKnownCart } from '@/lib/known-cart'
import { standInApi } from '@/test/api'
import { BLACK, cartOf } from '@/test/cart'
import { watchSight, watchSizes } from '@/test/observers'
import { PriceBar } from './PriceBar'

let sight: ReturnType<typeof watchSight>
beforeEach(() => {
  sight = watchSight()
  watchSizes()
})
afterEach(() => {
  cleanup()
  forgetCart()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

const ITEMS = '/api/v1/cart/items'
type Props = Partial<ComponentProps<typeof PriceBar>>

/** What the count in the header shows, from what the browser knows of its cart. */
const Count = () => <p aria-label="Count">{useKnownCart()?.cart.units ?? 'nothing'}</p>

/** A page with its price block, and the band at the bottom, as the frame of the shop has it. */
const Page = (props: Props) => (
  <>
    <main>
      <PriceBar
        sku="v-black"
        pricePaise={2999900}
        mrpPaise={3499900}
        inStock={true}
        name="Samsung Galaxy A56"
        {...props}
      >
        <p>The price block</p>
      </PriceBar>
    </main>
    <BottomBars>{null}</BottomBars>
    <Count />
  </>
)

const bar = () => screen.queryByRole('region', { name: 'Price and cart' })
const isShown = () => !bar()!.className.split(' ').includes('invisible')
const button = () => within(bar()!).queryByRole('button', { name: /^Add to cart/ })
const said = () => within(bar()!).getByRole('status').textContent

describe('when the bar shows', () => {
  it('is not on the page that the server makes', () => {
    const html = renderToString(<Page />)

    expect(html).toContain('The price block')
    expect(html).not.toContain('Price and cart')
    expect(html).not.toContain('Add to cart')
  })

  it('stands in the band, hidden while the price block is in sight', () => {
    render(<Page />)

    expect(bar()!.parentElement).toBe(document.getElementById(PAGE_BAR))
    expect(isShown()).toBe(false)
  })

  it('shows while the price block is out of sight', () => {
    render(<Page />)

    sight.isInSight(false)
    expect(isShown()).toBe(true)

    sight.isInSight(true)
    expect(isShown()).toBe(false)
  })

  it('watches the price block, and nothing else', () => {
    render(<Page />)

    expect(sight.count()).toBe(1)
    sight.isInSight(false)
    expect(screen.getByText('The price block').parentElement!.className).toBe('space-y-6')
  })

  // Otherwise the button would vanish under the keyboard.
  it('stays while the focus is inside it', () => {
    render(<Page />)
    sight.isInSight(false)
    act(() => button()!.focus())

    sight.isInSight(true)
    expect(isShown()).toBe(true)

    act(() => button()!.blur())
    expect(isShown()).toBe(false)
  })

  // The band around it lets presses through, for where it is hidden.
  it('takes presses, and is only for screens narrower than a laptop', () => {
    render(<Page />)

    expect(bar()!.className).toContain('pointer-events-auto')
    expect(bar()!.className).toContain('lg:hidden')
  })

  it('stops watching when the page goes', () => {
    const { unmount } = render(<Page />)

    unmount()

    expect(sight.count()).toBe(0)
  })

  it('shows nothing and watches nothing where the page has no band', () => {
    render(
      <PriceBar sku="v-black" pricePaise={2999900} mrpPaise={3499900} inStock name="A56">
        <p>The price block</p>
      </PriceBar>,
    )

    expect(screen.getByText('The price block')).toBeDefined()
    expect(bar()).toBeNull()
    expect(sight.count()).toBe(0)
  })

  // The browser's first picture of the page must be the server's, or React complains and draws it anew.
  it('comes after the page of the server has arrived', async () => {
    const complaints = vi.spyOn(console, 'error')
    const place = document.createElement('div')
    document.body.append(place)
    place.innerHTML = renderToString(<Page />)

    const root = await act(() => Promise.resolve(hydrateRoot(place, <Page />)))

    expect(bar()).not.toBeNull()
    expect(complaints).not.toHaveBeenCalled()
    act(() => root.unmount())
    place.remove()
  })
})

describe('what the bar shows', () => {
  it('is the price and the MRP of the price block, the MRP crossed out', () => {
    render(<Page />)

    const shown = within(bar()!)
    expect(shown.getByText('₹29,999')).toBeDefined()
    expect(shown.getByText('₹34,999').tagName).toBe('S')
    expect(bar()!.textContent).toMatch(/^₹29,999MRP ₹34,999Add to cart/)
  })

  // Crossed out, it would promise a lower price.
  it('shows the MRP when it is the price', () => {
    render(<Page pricePaise={3299900} mrpPaise={3299900} />)

    expect(bar()!.textContent).toMatch(/^₹32,999MRP ₹32,999/)
    expect(bar()!.querySelector('s')).toBeNull()
  })

  // These numbers do not fit together, so the bar cannot have worked any of them out.
  it('shows the numbers of the API as they are', () => {
    render(<Page pricePaise={5000} mrpPaise={10000} />)

    expect(bar()!.textContent).toMatch(/^₹50MRP ₹100/)
  })

  it.each([true, undefined])(
    'has a button of 44 pixels with the name of the product (in stock: %s)',
    (inStock) => {
      render(<Page inStock={inStock} />)

      expect(button()!.tagName).toBe('BUTTON')
      expect(button()!.textContent).toBe('Add to cart Samsung Galaxy A56')
      expect(button()!.className).toContain('h-11')
    },
  )

  it('says when the version is out of stock, and has no button', () => {
    render(<Page inStock={false} />)

    // In red with a red dot, as under the price.
    expect(within(bar()!).getByText('Out of stock').className).toContain('text-destructive')
    expect(button()).toBeNull()
    // Never twice "the" status of the page: the price block's own line says it to a screen reader.
    expect(within(bar()!).queryByRole('status')).toBeNull()
  })
})

describe('its button', () => {
  it('adds the version with the price that the bar shows, and the count follows', async () => {
    const api = standInApi()
    api.answers('post', ITEMS, cartOf([BLACK]))
    render(<Page />)
    sight.isInSight(false)

    await userEvent.click(button()!)

    await vi.waitFor(() => expect(said()).toBe('Added to your cart. Go to your cart'))
    expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([`POST ${ITEMS}`])
    expect(api.sent).toEqual([{ sku: 'v-black', quantity: 1, priceSeenPaise: 2999900 }])
    expect(screen.getByLabelText('Count').textContent).toBe(String(cartOf([BLACK]).units))
  })

  it('says why it did not work', async () => {
    standInApi().refuses('post', ITEMS, 'out_of_stock', 409)
    render(<Page />)

    await userEvent.click(button()!)

    await vi.waitFor(() =>
      expect(said()).toBe('This is out of stock just now, so it cannot go into your cart.'),
    )
  })

  it('stands in the row of the bar, and what happened on a line below it', () => {
    render(<Page />)

    const row = bar()!.firstElementChild!
    expect(row.className).toContain('flex-wrap')
    expect(button()!.parentElement!.className).toBe('contents text-sm')
    expect(within(bar()!).getByRole('status').className).toBe('basis-full')
  })

  it('begins anew for another version', async () => {
    standInApi().answers('post', ITEMS, cartOf([BLACK]))
    const { rerender } = render(<Page />)
    await userEvent.click(button()!)
    await vi.waitFor(() => expect(said()).toContain('Added to your cart.'))

    rerender(<Page sku="v-green" pricePaise={3199950} mrpPaise={3499900} />)

    expect(bar()!.textContent).toMatch(/^₹31,999.50MRP ₹34,999/)
    expect(said()).toBe('')
  })
})
