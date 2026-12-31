// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createRef } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import '@/test/dialog'
import { focusOn } from '@/lib/focus'
import { PanelButton, SidePanel } from './SidePanel'

beforeEach(() => {
  render(
    <SidePanel title="Categories" button="Categories">
      <p>What we sell</p>
      <a href="#audio">Audio</a>
    </SidePanel>,
  )
})
afterEach(cleanup)

const button = () => screen.getByRole('button', { name: 'Categories' })
const panel = () => screen.queryByRole('dialog', { name: 'Categories' })

it('opens, and closes with its button', async () => {
  expect(panel()).toBeNull()

  await userEvent.click(button())
  expect(panel()).not.toBeNull()

  await userEvent.click(screen.getByRole('button', { name: 'Close' }))
  expect(panel()).toBeNull()
})

it('is gone after a link in it was followed, because the header stays on the next page', async () => {
  await userEvent.click(button())
  await userEvent.click(screen.getByText('What we sell'))
  expect(panel()).not.toBeNull()

  await userEvent.click(screen.getByRole('link', { name: 'Audio' }))

  expect(panel()).toBeNull()
})

it('closes when somebody presses the dark area beside it', async () => {
  await userEvent.click(button())

  // For a browser, that area is the dialog itself.
  fireEvent.click(panel()!)

  expect(panel()).toBeNull()
})

it('tells the browser what its buttons do, for when our script is not there', () => {
  const { id } = document.querySelector('dialog')!
  const orders = [...document.querySelectorAll('button')].map((each) => [
    each.getAttribute('command'),
    each.getAttribute('commandfor'),
  ])

  expect(orders).toEqual([
    ['show-modal', id],
    ['close', id],
  ])
})

describe('for a panel with more in it, such as the cart', () => {
  const opened = vi.fn()
  const title = createRef<HTMLHeadingElement>()

  beforeEach(() => {
    cleanup()
    opened.mockClear()
    render(
      <SidePanel
        title="Your cart"
        button="Cart"
        label="Cart, 3 items"
        side="right"
        width="wide"
        onOpen={opened}
        titleRef={title}
      >
        <p>The lines</p>
      </SidePanel>,
    )
  })

  const dialog = () => document.querySelector('dialog')!

  it('comes in from the right, and is wider than the menu', () => {
    expect(dialog().className).toContain('ml-auto')
    expect(dialog().className).toContain('starting:open:translate-x-full')
    expect(dialog().className).not.toContain('-translate-x-full')
    expect(dialog().className).toContain('max-w-sm')
    expect(dialog().className).not.toContain('max-w-xs')
  })

  it('names its button as it is told', () => {
    expect(screen.getByRole('button', { name: 'Cart, 3 items' }).textContent).toBe('Cart')
  })

  it('says when its button opens it, once for each press', async () => {
    const cart = screen.getByRole('button', { name: 'Cart, 3 items' })

    await userEvent.click(cart)
    expect(opened).toHaveBeenCalledTimes(1)
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    await userEvent.click(cart)

    expect(opened).toHaveBeenCalledTimes(2)
  })

  it('lets its content give the focus to its title, which takes none of its own', async () => {
    await userEvent.click(screen.getByRole('button', { name: 'Cart, 3 items' }))
    const heading = screen.getByRole('heading', { name: 'Your cart' })
    // A dialog that opens gives the focus to the first thing inside that can take it, and that is "Close".
    expect(heading.hasAttribute('tabindex')).toBe(false)

    focusOn(title.current)

    expect(document.activeElement).toBe(heading)
  })

  it('shows beside its button what is given, outside the button', () => {
    cleanup()
    render(
      <SidePanel title="Your cart" button="Cart" beside={<span>3</span>}>
        <p>The lines</p>
      </SidePanel>,
    )

    const cart = screen.getByRole('button', { name: 'Cart' })
    expect(cart.textContent).toBe('Cart')
    expect(cart.nextElementSibling?.textContent).toBe('3')
    expect(cart.parentElement!.className).toContain('relative')
  })
})

it('comes in from the left, as wide as a menu, and its title takes no focus, without being told', () => {
  const dialog = document.querySelector('dialog')!
  expect(dialog.className).toContain('starting:open:-translate-x-full')
  expect(dialog.className).not.toContain('ml-auto')
  expect(dialog.className).toContain('max-w-xs')
  expect(screen.getByRole('heading', { hidden: true }).getAttribute('tabindex')).toBeNull()
  expect(button().getAttribute('aria-label')).toBeNull()
})

// P1 of issue 408: the menu has its icon on a phone, and "All categories" in the second row of a laptop.
// The admin's menu (#424): on sage, and its title only on a phone, where it is a window.
it('stands on the ground that it is given, and keeps its title for a phone when told', () => {
  cleanup()
  render(
    <SidePanel title="Admin menu" button="Menu" ground="secondary" staysOnLaptop titleOnPhoneOnly>
      <p>Orders</p>
    </SidePanel>,
  )
  const dialog = document.querySelector('dialog')!
  expect(dialog.className).toContain('bg-secondary')
  expect(dialog.className).not.toContain('bg-background')
  const title = screen.getByRole('heading', { name: 'Admin menu', hidden: true })
  expect(title.parentElement!.className).toContain('lg:group-not-open/panel:sr-only')
})

it('stands on the ground of the page, with its title everywhere, unless told', () => {
  const dialog = document.querySelector('dialog')!
  expect(dialog.className).toContain('bg-background')
  const title = screen.getByRole('heading', { name: 'Categories', hidden: true })
  expect(title.parentElement!.className).not.toContain('sr-only')
})

describe('opened by a second button somewhere else', () => {
  beforeEach(() => {
    cleanup()
    render(
      <>
        <SidePanel id="menu" title="Categories" button="Categories" buttonOnPhoneOnly>
          <a href="#audio">Audio</a>
        </SidePanel>
        <PanelButton panel="menu" kind="secondary">
          All categories
        </PanelButton>
      </>,
    )
  })

  it('opens the same panel, and the panel closes as before', async () => {
    await userEvent.click(screen.getByRole('button', { name: 'All categories' }))
    expect(panel()).not.toBeNull()

    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(panel()).toBeNull()
  })

  it('tells the browser too, and shows its own button on a phone only', () => {
    const opening = [...document.querySelectorAll('button')]
      .filter((each) => each.getAttribute('command') === 'show-modal')
      .map((each) => [each.textContent, each.getAttribute('commandfor')])

    expect(document.querySelector('dialog')!.id).toBe('menu')
    expect(opening).toEqual([
      ['Categories', 'menu'],
      ['All categories', 'menu'],
    ])
    // Hidden on a laptop is only the button: a dialog inside something hidden would not show.
    expect(button().parentElement!.className).toContain('lg:hidden')
    expect(document.querySelector('dialog')!.parentElement!.className).not.toContain('hidden')
  })
})
