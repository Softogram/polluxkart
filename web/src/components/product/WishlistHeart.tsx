'use client'

import { Heart } from 'lucide-react'
import { useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import {
  addToWishlist,
  isWished,
  keepForAfterSignIn,
  removeFromWishlist,
  useWishlistOfThisPage,
} from '@/lib/known-wishlist'
import { goTo } from '@/lib/open-anew'
import { signInAddress } from '@/lib/sign-in'
import { useVisitor } from '@/lib/visitor'

interface Props {
  /** The id of the product. A wish is the whole product, whichever version the page shows. */
  product: string
  /** Of the product, for the name of the button: a page of a list has many hearts. */
  name: string
  /** On a card it stands over the corner of the picture, and what went wrong below it. */
  isOnCard?: boolean
}

/**
 * Puts the product into the wishlist of whoever is signed in, or takes it out. Filled while it is in. A stranger is
 * led to sign in, and the tab saves the product afterwards. The page stays the same for everybody: only this asks.
 */
export function WishlistHeart({ product, name, isOnCard = false }: Props) {
  const visitor = useVisitor()
  const { wishlist, afterSignIn } = useWishlistOfThisPage()
  const [pending, setPending] = useState(false)
  const [news, setNews] = useState<{ done: boolean; text: string } | null>(null)
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const wished = isWished(wishlist, product)
  const shown =
    news ??
    (afterSignIn?.product === product ? { done: afterSignIn.saved, text: afterSignIn.text } : null)

  function signIn() {
    keepForAfterSignIn(product)
    // A whole new page, so a page of a list needs no router for each of its hearts.
    goTo(signInAddress(location.pathname + location.search))
  }

  async function press() {
    if (visitor?.signedIn === false) return signIn()
    // One press, one request: the button is off from the press until the answer.
    setPending(true)
    setNews(null)
    try {
      if (wished) {
        await removeFromWishlist(product)
        setNews({ done: true, text: 'Removed from your wishlist.' })
      } else {
        await addToWishlist(product)
        setNews({ done: true, text: 'Added to your wishlist.' })
      }
    } catch (error) {
      // The session ended while the page was open.
      if (error instanceof ApiError && error.code === 'unauthenticated' && !wished) return signIn()
      setNews({ done: false, text: explain(error) })
    } finally {
      setPending(false)
    }
  }

  return (
    <div
      className={
        isOnCard
          ? 'absolute top-4 right-4 flex flex-col items-end gap-1 sm:top-5 sm:right-5'
          : 'flex shrink-0 flex-col items-end gap-1'
      }
    >
      <span className={isOnCard ? 'rounded-md bg-card shadow-sm' : undefined}>
        <Button
          kind="ghost"
          size="icon"
          pending={pending}
          disabled={!canPress}
          onClick={() => void press()}
          aria-label={`${wished ? 'Remove' : 'Add'} ${name} ${wished ? 'from' : 'to'} your wishlist`}
        >
          {!pending && <Heart aria-hidden className={wished ? 'fill-current' : undefined} />}
        </Button>
      </span>
      <div
        role="status"
        className={`text-right ${isOnCard ? 'max-w-40 text-xs' : 'max-w-48 text-sm'}`}
      >
        {shown &&
          (shown.done ? (
            // The heart shows it to the eye.
            <p className="sr-only">{shown.text}</p>
          ) : (
            <p
              className={
                isOnCard ? 'rounded-md bg-card p-2 text-destructive shadow-sm' : 'text-destructive'
              }
            >
              {shown.text}
            </p>
          ))}
      </div>
    </div>
  )
}

const nothingToWatch = () => () => {}
