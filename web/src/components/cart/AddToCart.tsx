'use client'

import { useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { explain } from '@/lib/api/explain'
import { addToCart } from '@/lib/cart'

interface Props {
  /** The id of the version that goes into the cart. */
  sku: string
  /**
   * The price of one that the page shows beside the button. The cart remembers it, only to say later when the price
   * changed, also when this page is older than a change. It is never charged.
   */
  priceSeenPaise: number
  /** Of the product, for a screen reader, when several buttons stand on one page. */
  name?: string
  /** On a card the message has less room. */
  isSmall?: boolean
  /**
   * In a bar, the button stands in the bar's row, beside what comes before it, and what happened stands on a line
   * of its own below that row. The bar must be a flex box that wraps.
   */
  isInBar?: boolean
}

/**
 * Puts one of a version into the cart of this browser, and stays on the page. A short message beside the button
 * says what happened, also to a screen reader. The server decides whether it may go in, and says why not.
 */
export function AddToCart({ sku, priceSeenPaise, name, isSmall = false, isInBar = false }: Props) {
  const [pending, setPending] = useState(false)
  const [news, setNews] = useState<{ added: boolean; text: string } | null>(null)
  // Without our script, a press would do nothing.
  const canAdd = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  async function add() {
    // One press, one request: the button is off from the press until the answer, so a second press does nothing.
    setPending(true)
    setNews(null)
    try {
      await addToCart(sku, priceSeenPaise)
      setNews({ added: true, text: 'Added to your cart.' })
    } catch (error) {
      setNews({ added: false, text: explain(error) })
    } finally {
      setPending(false)
    }
  }

  return (
    <div className={isInBar ? 'contents text-sm' : `space-y-1 ${isSmall ? 'text-xs' : 'text-sm'}`}>
      <Button
        size={isSmall ? 'wide' : 'default'}
        pending={pending}
        disabled={!canAdd}
        onClick={() => void add()}
      >
        Add to cart
        {name && (
          <>
            {' '}
            <span className="sr-only">{name}</span>
          </>
        )}
      </Button>
      <div role="status" className={isInBar ? 'basis-full' : undefined}>
        {news && (
          <p
            className={`${isInBar ? 'pt-1 ' : ''}${news.added ? 'font-medium' : 'text-destructive'}`}
          >
            {news.text}
            {news.added && (
              <>
                {' '}
                <TextLink href="/cart" prefetch={false}>
                  Go to your cart
                </TextLink>
              </>
            )}
          </p>
        )}
      </div>
      <p className="hidden text-muted-foreground noscript:block">
        Adding to the cart needs JavaScript.
      </p>
    </div>
  )
}

const nothingToWatch = () => () => {}
