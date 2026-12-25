'use client'

import { useEffect, useRef, type ReactNode } from 'react'

/** The place in the band where a page puts a bar of its own, with a portal. It stands above the bar of compare. */
export const PAGE_BAR = 'page-bar'

/** The ring around what has the focus stands 2 pixels outside it and is 2 pixels wide, and should be seen too. */
const ROOM_FOR_THE_RING = 8

/** Milliseconds after which the browser has moved the page to what got the focus, if it does so at all. */
const BROWSER_IS_DONE = 100

/**
 * Everything that stays at the bottom of the screen while the page moves: a page's own bar, such as the price of a
 * product on a phone, and below it the bar of compare. It is one part of the page, which stays there until the
 * footer comes, so no bar covers another one or the footer. A bar that nobody sees lets presses through.
 *
 * Its height is the room that the browser keeps clear when the keyboard leads somewhere, see the main layout. When
 * it grows over what has the focus, it moves that thing above itself.
 *
 * It does the same when the browser left the focus below it. Safari moves the page a moment after the focus, and
 * not at all when the page moves in between, such as by a card that rises under the pointer (#385).
 */
export function BottomBars({ children }: { children: ReactNode }) {
  const band = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const bars = band.current!
    const page = document.documentElement
    let before = 0
    const measure = () => {
      const { height } = bars.getBoundingClientRect()
      page.style.setProperty('--bottom-bars', `${Math.ceil(height) + ROOM_FOR_THE_RING}px`)
      if (height > before) keepTheFocusInSight(bars)
      before = height
    }
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(bars)

    let later: number | undefined
    const lookAgain = () => {
      window.clearTimeout(later)
      later = window.setTimeout(() => {
        // Not after a press with the mouse: the page would move away under the pointer.
        if (document.activeElement?.matches(':focus-visible')) keepTheFocusInSight(bars)
      }, BROWSER_IS_DONE)
    }
    document.addEventListener('focusin', lookAgain)
    return () => {
      document.removeEventListener('focusin', lookAgain)
      window.clearTimeout(later)
      observer.disconnect()
      page.style.removeProperty('--bottom-bars')
    }
  }, [])

  return (
    <div ref={band} className="pointer-events-none sticky bottom-0 z-10">
      <div id={PAGE_BAR} />
      {children}
    </div>
  )
}

/**
 * Moves what has the focus above the band, when the band now stands over it. The browser keeps the room of the
 * band clear then. What is inside the band or in a dialog over the page is not covered, and neither is what stands
 * above the band or out of sight.
 */
function keepTheFocusInSight(bars: HTMLElement) {
  const focused = document.activeElement
  if (focused === null || focused === document.body || bars.contains(focused)) return
  if (focused.closest('dialog[open]') !== null) return
  const { top, bottom } = focused.getBoundingClientRect()
  const band = bars.getBoundingClientRect()
  if (bottom <= band.top || top >= band.bottom) return
  focused.scrollIntoView({ block: 'nearest' })
}
