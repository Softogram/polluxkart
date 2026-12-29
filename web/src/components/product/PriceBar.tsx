'use client'

import { useEffect, useRef, useState, useSyncExternalStore, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { AddToCart } from '@/components/cart/AddToCart'
import { PAGE_BAR } from '@/components/store/BottomBars'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { formatPaise } from '@/lib/format'
import { OUT_OF_STOCK } from './Availability'

interface Props {
  /** The id of the chosen version, which the button adds. */
  sku: string
  /** Of the chosen version, as the price block shows them. Never worked out here. */
  pricePaise: number
  mrpPaise: number
  /** Unknown when nobody could check the stock. Then the button stands there, and the server decides. */
  inStock: boolean | undefined
  /** Of the product, for a screen reader. */
  name: string
  /** The price block of the page, with its own button. */
  children: ReactNode
}

/**
 * The price block of a product's page, and on a phone a bar at the bottom of the screen that stands in for it while
 * it is out of sight: the same price, and the same "Add to cart". Somebody who reads the description and the
 * specifications has the button in reach. The bar stays while the focus is inside it, so that it never goes away
 * under the keyboard.
 *
 * The server knows nothing of the bar, so the page stays the same for everybody. It goes into the band at the bottom
 * of the screen, which keeps its place there also while it is hidden, see BottomBars.
 */
export function PriceBar({ sku, pricePaise, mrpPaise, inStock, name, children }: Props) {
  const block = useRef<HTMLDivElement>(null)
  const bar = useRef<HTMLElement>(null)
  // Only in the browser, after the page of the server: a button there would do nothing without our script.
  const band = useSyncExternalStore(
    nothingToWatch,
    () => document.getElementById(PAGE_BAR),
    () => null,
  )
  const [isBlockInSight, setBlockInSight] = useState(true)
  const [hasFocus, setFocus] = useState(false)

  useEffect(() => {
    if (band === null) return
    const observer = new IntersectionObserver(([seen]) => setBlockInSight(seen!.isIntersecting))
    observer.observe(block.current!)
    // Where the focus goes next, or nothing when it leaves the page.
    const section = bar.current!
    const moved = ({ relatedTarget }: FocusEvent) =>
      setFocus(relatedTarget instanceof Node && section.contains(relatedTarget))
    const came = () => setFocus(true)
    section.addEventListener('focusin', came)
    section.addEventListener('focusout', moved)
    return () => {
      observer.disconnect()
      section.removeEventListener('focusin', came)
      section.removeEventListener('focusout', moved)
    }
  }, [band])

  const mrp = formatPaise(mrpPaise)
  const isShown = !isBlockInSight || hasFocus
  return (
    <>
      <div ref={block} className="space-y-6">
        {children}
      </div>
      {band !== null &&
        createPortal(
          <section
            ref={bar}
            aria-label="Price and cart"
            className={`pointer-events-auto border-t border-border bg-background lg:hidden ${isShown ? '' : 'invisible'}`}
          >
            <div
              className={`${PAGE_WIDTH} flex flex-wrap items-center justify-between gap-x-4 py-2`}
            >
              <div className="min-w-0">
                <p className="font-heading text-lg font-bold">{formatPaise(pricePaise)}</p>
                <p className="text-xs text-muted-foreground">
                  MRP {pricePaise < mrpPaise ? <s>{mrp}</s> : mrp}
                </p>
              </div>
              {inStock === false ? (
                <p className={`text-sm ${OUT_OF_STOCK}`}>Out of stock</p>
              ) : (
                // Another version begins without the sentence of the one before.
                <AddToCart key={sku} sku={sku} priceSeenPaise={pricePaise} name={name} isInBar />
              )}
            </div>
          </section>,
          band,
        )}
    </>
  )
}

const nothingToWatch = () => () => {}
