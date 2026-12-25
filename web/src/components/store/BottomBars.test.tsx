// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { CompareBar } from '@/components/product/CompareBar'
import { choose } from '@/lib/chosen-to-compare'
import { placeAt, watchSizes } from '@/test/observers'
import { BottomBars, PAGE_BAR } from './BottomBars'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/p/galaxy-a56',
}))

let sizes: ReturnType<typeof watchSizes>
beforeEach(() => void (sizes = watchSizes()))
afterEach(() => {
  cleanup()
  act(() => choose(null, []))
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

/** jsdom's screen is 768 pixels high. */
const SCREEN = window.innerHeight

/** A page with a button, a dialog over it, and the band below. */
function open() {
  const page = render(
    <>
      <main>
        <button>Choose</button>
        <dialog open aria-label="A picture">
          <button>Close</button>
        </dialog>
      </main>
      <BottomBars>
        <CompareBar />
      </BottomBars>
    </>,
  )
  const band = document.getElementById(PAGE_BAR)!.parentElement!
  return { ...page, band }
}

const room = () => document.documentElement.style.getPropertyValue('--bottom-bars')

describe('the band at the bottom of the screen', () => {
  it('has the place of a page bar first, and the bar of compare below it', () => {
    const { band } = open()
    act(() => choose({ slug: 'phones', name: 'Phones' }, ['a', 'b']))

    const compare = screen.getByRole('region', { name: 'Compare' })
    expect([...band.children]).toEqual([document.getElementById(PAGE_BAR), compare])
    expect(band.className).toContain('sticky bottom-0')
    expect(compare.className).not.toContain('sticky')
  })

  // A bar that nobody sees must not take a press from the page behind it.
  it('lets presses through where no bar shows', () => {
    const { band } = open()
    act(() => choose({ slug: 'phones', name: 'Phones' }, ['a']))

    expect(band.className).toContain('pointer-events-none')
    expect(screen.getByRole('region', { name: 'Compare' }).className).toContain(
      'pointer-events-auto',
    )
  })
})

describe('the room for the focus', () => {
  it('is the height of the band and of the ring', () => {
    const { band } = open()
    expect(room()).toBe('8px')

    sizes.place(band, SCREEN - 61, 61)
    expect(room()).toBe('69px')

    // Rather a pixel too much than a ring cut off.
    sizes.place(band, SCREEN - 60.4, 60.4)
    expect(room()).toBe('69px')

    sizes.place(band, SCREEN - 140, 140)
    expect(room()).toBe('148px')

    sizes.place(band, SCREEN, 0)
    expect(room()).toBe('8px')
  })

  it('goes with the band, such as on a page for admins', () => {
    const { band, unmount } = open()
    sizes.place(band, SCREEN - 61, 61)

    unmount()

    expect(room()).toBe('')
    expect(sizes.count()).toBe(0)
  })
})

describe('what has the focus', () => {
  /** The button of the page, with the focus, at this place. Says how often the browser was asked to move it. */
  const focusAt = (name: string, top: number) => {
    const button = screen.getByRole('button', { name })
    placeAt(button, top, 44)
    const moved = vi.fn()
    button.scrollIntoView = moved
    button.focus()
    return moved
  }

  it('is moved above the band when the band grows over it', () => {
    const { band } = open()
    const moved = focusAt('Choose', SCREEN - 50)

    sizes.place(band, SCREEN - 61, 61)

    expect(moved).toHaveBeenCalledOnce()
    expect(moved).toHaveBeenCalledWith({ block: 'nearest' })
  })

  it('stays where it is above the band', () => {
    const { band } = open()
    const moved = focusAt('Choose', SCREEN - 61 - 44)

    sizes.place(band, SCREEN - 61, 61)

    expect(moved).not.toHaveBeenCalled()
  })

  it('stays where it is when the band shrinks', () => {
    const { band } = open()
    sizes.place(band, SCREEN - 140, 140)
    const moved = focusAt('Choose', SCREEN - 100)

    sizes.place(band, SCREEN - 61, 61)

    expect(moved).not.toHaveBeenCalled()
  })

  it('is not covered inside a dialog over the page', () => {
    const { band } = open()
    const moved = focusAt('Close', SCREEN - 50)

    sizes.place(band, SCREEN - 61, 61)

    expect(moved).not.toHaveBeenCalled()
  })

  it('is not covered inside the band', () => {
    const { band } = open()
    act(() => choose({ slug: 'phones', name: 'Phones' }, ['a']))
    const moved = focusAt('Clear', SCREEN - 50)

    sizes.place(band, SCREEN - 61, 61)

    expect(moved).not.toHaveBeenCalled()
  })

  // Safari drops its own move when the page moves at the same moment (#385).
  it('is moved above the band when the browser left it there', () => {
    vi.useFakeTimers()
    const { band } = open()
    sizes.place(band, SCREEN - 61, 61)
    const moved = focusAt('Choose', SCREEN - 50)
    expect(moved).not.toHaveBeenCalled()

    vi.runAllTimers()

    expect(moved).toHaveBeenCalledOnce()
    expect(moved).toHaveBeenCalledWith({ block: 'nearest' })
  })

  it('stays where the browser moved it', () => {
    vi.useFakeTimers()
    const { band } = open()
    sizes.place(band, SCREEN - 61, 61)
    const moved = focusAt('Choose', SCREEN - 50)
    placeAt(screen.getByRole('button', { name: 'Choose' }), SCREEN - 61 - 8 - 44, 44)

    vi.runAllTimers()

    expect(moved).not.toHaveBeenCalled()
  })

  // The page would move away under the pointer, and the press would miss.
  it('stays where it is while somebody presses it with the mouse', () => {
    vi.useFakeTimers()
    const { band } = open()
    sizes.place(band, SCREEN - 61, 61)
    const moved = focusAt('Choose', SCREEN - 50)
    const matches = vi.spyOn(document.activeElement!, 'matches').mockReturnValue(false)

    vi.runAllTimers()

    expect(matches).toHaveBeenCalledWith(':focus-visible')
    expect(moved).not.toHaveBeenCalled()
  })

  it('is left alone after the band is gone', () => {
    vi.useFakeTimers()
    const { band, unmount } = open()
    sizes.place(band, SCREEN - 61, 61)

    unmount()
    vi.clearAllTimers()
    document.body.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))

    expect(vi.getTimerCount()).toBe(0)
  })

  // Then the page itself is "what has the focus", and it stands under the band too.
  it('may be nowhere', () => {
    const { band } = open()
    const moved = focusAt('Choose', SCREEN - 50)
    act(() => (document.activeElement as HTMLElement).blur())
    placeAt(document.body, 0, 2000)
    const pageMoved = vi.fn()
    document.body.scrollIntoView = pageMoved

    sizes.place(band, SCREEN - 61, 61)

    expect(document.activeElement).toBe(document.body)
    expect(moved).not.toHaveBeenCalled()
    expect(pageMoved).not.toHaveBeenCalled()
    Reflect.deleteProperty(document.body, 'getBoundingClientRect')
    Reflect.deleteProperty(document.body, 'scrollIntoView')
  })
})
