'use client'

import { ShoppingCart } from 'lucide-react'
import Link from 'next/link'
import { useEffect, useRef, useState } from 'react'
import { Empty } from '@/components/states/States'
import { buttonStyle } from '@/components/ui/Button'
import type { Cart } from '@/lib/cart'
import { cartOfPage, requestsSoFar, useKnownCart } from '@/lib/known-cart'
import { LineList, News, Notes, Subtotal, useCartChanges } from './Lines'

/**
 * The page of the cart: its lines, what they cost together, and the way to the checkout. It shows the cart that the
 * server read for the page, and then every answer that came later, also of a press in the drawer over it. Each line
 * is that of `Lines.tsx`.
 */
export function CartLines({ cart: first }: { cart: Cart }) {
  const cart = useCartOfPage(first)
  const changes = useCartChanges(cart)
  const heading = useRef<HTMLHeadingElement>(null)

  return (
    <>
      {cart.lines.length === 0 ? (
        <Empty
          icon={ShoppingCart}
          title="Your cart is empty"
          next={{ href: '/', text: 'Go shopping' }}
          isPage
        >
          What you add to your cart waits here until you order it.
        </Empty>
      ) : (
        <div className="grid items-start gap-6 lg:grid-cols-3">
          <h1 ref={heading} className="text-2xl font-bold outline-none lg:col-span-3">
            Your cart
          </h1>
          <Notes cart={cart} className="lg:col-span-3" />
          <LineList
            cart={cart}
            changes={changes}
            top={heading}
            className="rounded-lg border border-border lg:col-span-2"
          />
          <section aria-label="Summary" className="space-y-2 rounded-lg border border-border p-4">
            <Subtotal cart={cart} />
            <Link href="/checkout" prefetch={false} className={`${buttonStyle()} w-full`}>
              Go to checkout
            </Link>
          </section>
        </div>
      )}
      <News changes={changes} />
    </>
  )
}

/**
 * The cart that the server read, until an answer came that is newer than the page. The count in the header learns it
 * too, without asking.
 */
function useCartOfPage(first: Cart): Cart {
  const [since] = useState(requestsSoFar)
  const known = useKnownCart()
  useEffect(() => cartOfPage(first), [first])
  return known !== null && known.asked > since ? known.cart : first
}
