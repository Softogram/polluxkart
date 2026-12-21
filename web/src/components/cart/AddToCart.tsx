'use client'

import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { explain } from '@/lib/api/explain'
import { addToCart } from '@/lib/cart'

interface Props {
  /** The id of the version that goes into the cart. */
  sku: string
  /** Of the product, for a screen reader, when several buttons stand on one page. */
  name?: string
  /** On a card the message has less room. */
  isSmall?: boolean
}

/**
 * Puts one of a version into the cart of this browser, and stays on the page. A short message beside the button
 * says what happened, also to a screen reader. The server decides whether it may go in, and says why not.
 */
export function AddToCart({ sku, name, isSmall = false }: Props) {
  const asked = useRef(false)
  const [pending, setPending] = useState(false)
  const [news, setNews] = useState<{ added: boolean; text: string } | null>(null)
  // Without our script, a press would do nothing.
  const canAdd = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  async function add() {
    // One press, one request, however quickly somebody presses twice.
    if (asked.current) return
    asked.current = true
    setPending(true)
    setNews(null)
    try {
      await addToCart(sku)
      setNews({ added: true, text: 'Added to your cart.' })
    } catch (error) {
      setNews({ added: false, text: explain(error) })
    } finally {
      asked.current = false
      setPending(false)
    }
  }

  return (
    <div className={`space-y-1 ${isSmall ? 'text-xs' : 'text-sm'}`}>
      <Button pending={pending} disabled={!canAdd} onClick={() => void add()}>
        Add to cart
        {name && (
          <>
            {' '}
            <span className="sr-only">{name}</span>
          </>
        )}
      </Button>
      <div role="status">
        {news && (
          <p className={news.added ? 'font-medium' : 'text-destructive'}>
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
