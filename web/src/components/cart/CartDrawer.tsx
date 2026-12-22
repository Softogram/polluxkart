'use client'

import { ShoppingCart } from 'lucide-react'
import Link from 'next/link'
import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { SidePanel } from '@/components/store/SidePanel'
import { buttonStyle } from '@/components/ui/Button'
import { itemsIn } from '@/lib/items'
import { askForCart, useKnownCart } from '@/lib/known-cart'
import { Waiting } from './Waiting'

// What the drawer shows comes only when somebody opens it, so that no page loads it before.
const CartInDrawer = lazy(() => import('./CartInDrawer'))

/**
 * The cart button of the header, with the number of things in the cart, and the drawer that it opens. It asks for the
 * cart from the browser, once on each page that the browser loads: the pages are the same for everybody, so the
 * server never reads the cookie of a cart for them. Signed in, that answer also merges the cart of before sign-in and
 * makes the browser forget its cookie (#126). Every later change of the cart tells the number by its answer.
 */
export function CartDrawer() {
  const units = useKnownCart()?.cart.units ?? 0
  const [isOpened, setOpened] = useState(false)
  const [failure, setFailure] = useState<unknown>(null)
  const title = useRef<HTMLHeadingElement>(null)

  useEffect(() => {
    // A failure loses nothing: the number stays away, and the next page asks again.
    void askForCart().catch(() => {})
    // The back button can bring a page back as it was, with the number of before.
    const returned = ({ persisted }: PageTransitionEvent) => {
      if (persisted) void askForCart().catch(() => {})
    }
    window.addEventListener('pageshow', returned)
    return () => window.removeEventListener('pageshow', returned)
  }, [])

  /** Prices and stock may have changed since the page loaded, so the drawer asks again. */
  async function read() {
    setFailure(null)
    try {
      await askForCart()
    } catch (error) {
      setFailure(error)
    }
  }

  return (
    <SidePanel
      title="Your cart"
      side="right"
      isWide
      label={units > 0 ? `Cart, ${itemsIn(units)}` : 'Cart'}
      button={
        <>
          <ShoppingCart aria-hidden />
          {/* Room for the number over the corner of the icon. */}
          <span className="sr-only sm:not-sr-only sm:ml-2">Cart</span>
        </>
      }
      beside={units > 0 && <Count units={units} />}
      onOpen={() => {
        setOpened(true)
        void read()
      }}
      titleRef={title}
    >
      {isOpened ? (
        <Suspense fallback={<Waiting />}>
          <CartInDrawer failure={failure} onRetry={read} title={title} />
        </Suspense>
      ) : (
        <div className="space-y-4 pt-2">
          <p className="hidden text-sm noscript:block">Your cart opens here with JavaScript.</p>
          <Link href="/cart" prefetch={false} className={`${buttonStyle()} w-full`}>
            View cart
          </Link>
        </div>
      )}
    </SidePanel>
  )
}

/**
 * The number over the corner of the icon, as the first version had it. It stands beside the button and not in it,
 * because a name must hold what its button shows, word for word, for those who press a button by saying what it
 * shows. The name of the button says the number already, so a screen reader does not read it again.
 */
function Count({ units }: { units: number }) {
  return (
    <span
      aria-hidden
      className="pointer-events-none absolute top-1 left-6 flex h-5 min-w-5 items-center justify-center rounded-full bg-primary px-1 text-xs font-semibold text-primary-foreground tabular-nums"
    >
      {units > 9 ? '9+' : units}
    </span>
  )
}
