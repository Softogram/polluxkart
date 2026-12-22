'use client'

import { ShoppingCart } from 'lucide-react'
import Link from 'next/link'
import type { RefObject } from 'react'
import { Failed } from '@/components/states/Failed'
import { Empty } from '@/components/states/States'
import { buttonStyle } from '@/components/ui/Button'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { Cart } from '@/lib/cart'
import { useKnownCart } from '@/lib/known-cart'
import { LineList, News, Notes, Subtotal, useCartChanges } from './Lines'
import { Waiting } from './Waiting'

interface Props {
  /** Of the last read, which matters only while no cart is known. */
  failure: unknown
  onRetry: () => Promise<void>
  /** The title of the drawer, where the keyboard goes on after a line was removed. */
  title: RefObject<HTMLHeadingElement | null>
}

/**
 * What the drawer shows: the cart that the browser knows, with the lines of the page of the cart. The sum, the way to
 * the checkout and the way to the page of the cart stand first, so a long cart does not hide them. It loads only when
 * the drawer opens.
 */
export default function CartInDrawer({ failure, onRetry, title }: Props) {
  const known = useKnownCart()

  if (known !== null) return <Shown cart={known.cart} title={title} />
  if (failure === null) return <Waiting />
  return (
    <Failed reference={failure instanceof ApiError ? failure.requestId : null} onRetry={onRetry}>
      {explain(failure)}
    </Failed>
  )
}

function Shown({ cart, title }: { cart: Cart; title: Props['title'] }) {
  const changes = useCartChanges(cart)

  return (
    <>
      {cart.lines.length === 0 ? (
        <Empty
          icon={ShoppingCart}
          title="Your cart is empty"
          next={{ href: '/', text: 'Go shopping' }}
        >
          What you add to your cart waits here until you order it.
        </Empty>
      ) : (
        <div className="space-y-4 pt-2">
          <section aria-label="Summary" className="space-y-2">
            <Subtotal cart={cart} heading="h3" />
            <Link href="/checkout" prefetch={false} className={`${buttonStyle()} w-full`}>
              Go to checkout
            </Link>
            <Link
              href="/cart"
              prefetch={false}
              className={`${buttonStyle({ kind: 'outline' })} w-full`}
            >
              View cart
            </Link>
          </section>
          <Notes cart={cart} />
          <LineList
            cart={cart}
            changes={changes}
            top={title}
            isCompact
            className="border-y border-border"
          />
        </div>
      )}
      <News changes={changes} />
    </>
  )
}
