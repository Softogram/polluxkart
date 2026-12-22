'use client'

import { Heart } from 'lucide-react'
import Link from 'next/link'
import { useEffect, useRef, useState } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button, buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { explain } from '@/lib/api/explain'
import { addToCart } from '@/lib/cart'
import { formatPaise } from '@/lib/format'
import {
  removeFromWishlist,
  requestsSoFar,
  useKnownWishlist,
  wishlistOfPage,
  type Wish,
  type Wishlist,
} from '@/lib/known-wishlist'
import { pageOfProduct } from '@/lib/product-page'

/** What happened to one wish, beside it. */
interface Note {
  product: string
  text: string
  /** It went into the cart: the note leads there. */
  toCart?: boolean
}

/**
 * The page of the wishlist: the wishlist that the server read for the page, and then every answer that came later.
 * A product with one version on sale moves to the cart from here. One with several leads to its page, which shows them.
 */
export function WishList({ wishlist: first }: { wishlist: Wishlist }) {
  const wishlist = useWishlistOfPage(first)
  const heading = useRef<HTMLHeadingElement>(null)
  const [pending, setPending] = useState<string | null>(null)
  const [note, setNote] = useState<Note | null>(null)
  // A wish that went away takes its note with it, so the page says it once for all.
  const [news, setNews] = useState<{ text: string; toCart: boolean } | null>(null)

  async function change(wish: Wish, work: () => Promise<Note | null>) {
    setPending(wish.product)
    setNote(null)
    setNews(null)
    try {
      const after = await work()
      setNote(after)
    } finally {
      setPending(null)
    }
  }

  const gone = (text: string, toCart = false): null => {
    setNews({ text, toCart })
    // The button that was pressed went with its wish, and the keyboard must not start at the top again.
    heading.current?.focus()
    return null
  }

  const remove = (wish: Wish) =>
    change(wish, async () => {
      try {
        await removeFromWishlist(wish.product)
        return gone(`${wish.name} is no longer in your wishlist.`)
      } catch (error) {
        return { product: wish.product, text: explain(error) }
      }
    })

  const moveToCart = (wish: Wish, sku: string, pricePaise: number) =>
    change(wish, async () => {
      try {
        await addToCart(sku, pricePaise)
      } catch (error) {
        // It stays in the wishlist, which says why.
        return { product: wish.product, text: explain(error) }
      }
      try {
        await removeFromWishlist(wish.product)
        return gone(`${wish.name} is in your cart now.`, true)
      } catch {
        return {
          product: wish.product,
          text: 'It is in your cart, but we could not take it out of your wishlist. Remove it here.',
          toCart: true,
        }
      }
    })

  return (
    <>
      <h1 ref={heading} tabIndex={-1} className="text-2xl font-bold outline-none">
        Your wishlist
      </h1>
      <div role="status">
        {news && (
          <p className="font-medium">
            {news.text}
            {news.toCart && (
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
      {wishlist.items.length === 0 ? (
        <Empty
          icon={Heart}
          title="Your wishlist is empty"
          next={{ href: '/', text: 'Go shopping' }}
        >
          Press the heart on any product to save it here.
        </Empty>
      ) : (
        <ul className="divide-y divide-border rounded-lg border border-border">
          {wishlist.items.map((wish) => (
            <li key={wish.product} className="flex gap-4 p-4">
              <WishLine
                wish={wish}
                pending={pending === wish.product}
                note={note?.product === wish.product ? note : null}
                onRemove={() => void remove(wish)}
                onMoveToCart={(sku, pricePaise) => void moveToCart(wish, sku, pricePaise)}
              />
            </li>
          ))}
        </ul>
      )}
    </>
  )
}

interface LineProps {
  wish: Wish
  pending: boolean
  note: Note | null
  onRemove: () => void
  onMoveToCart: (sku: string, pricePaise: number) => void
}

function WishLine({ wish, pending, note, onRemove, onMoveToCart }: LineProps) {
  const { slug, name, brand, picture, onSale, pricePaise, mrpPaise, discountPercent } = wish
  const { severalPrices, onlyVersion } = wish
  // With the buttons alone, somebody who cannot see the page would not know which is which.
  const which = <span className="sr-only">{name}</span>
  return (
    <>
      {/* The name beside it says what it shows, and leads to its page. */}
      <div className="w-20 shrink-0 sm:w-28">
        {picture ? (
          <ProductPicture
            files={picture.files}
            alt=""
            sizes="(min-width: 640px) 7rem, 5rem"
            className="w-full"
          />
        ) : (
          <span className="block aspect-square rounded-md bg-muted" />
        )}
      </div>
      <div className="min-w-0 flex-1 space-y-3">
        <div className="space-y-1 break-words">
          <p className="text-xs tracking-wide text-muted-foreground uppercase">{brand}</p>
          <h2 className="font-body text-base font-medium">
            <TextLink href={pageOfProduct(slug)} prefetch={false}>
              {name}
            </TextLink>
          </h2>
          {onSale && pricePaise != null && mrpPaise != null ? (
            <div className="flex flex-wrap items-center gap-x-2">
              <p className="font-heading text-lg font-bold">
                {severalPrices && <span className="font-body text-sm font-normal">From </span>}
                {formatPaise(pricePaise)}
              </p>
              {mrpPaise > pricePaise && (
                <p className="text-xs text-muted-foreground">
                  MRP <s>{formatPaise(mrpPaise)}</s>
                </p>
              )}
              {discountPercent != null && discountPercent > 0 && (
                <Badge kind="secondary">{discountPercent}% off</Badge>
              )}
            </div>
          ) : (
            <p className="font-medium">No longer sold</p>
          )}
        </div>
        <div className="flex flex-wrap gap-2">
          {onSale && onlyVersion != null && pricePaise != null && (
            <Button pending={pending} onClick={() => onMoveToCart(onlyVersion, pricePaise)}>
              Move to cart {which}
            </Button>
          )}
          {onSale && onlyVersion == null && (
            <Link
              href={pageOfProduct(slug)}
              prefetch={false}
              className={buttonStyle({ kind: 'outline' })}
            >
              Choose a version {which}
            </Link>
          )}
          <Button kind="outline" disabled={pending} onClick={onRemove}>
            Remove {which}
          </Button>
        </div>
        <div role="status" className="text-sm">
          {note && (
            <p className="text-destructive">
              {note.text}
              {note.toCart && (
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
      </div>
    </>
  )
}

/** The wishlist that the server read, until an answer came that is newer than the page. Every heart learns it too. */
function useWishlistOfPage(first: Wishlist): Wishlist {
  const [since] = useState(requestsSoFar)
  const known = useKnownWishlist()
  useEffect(() => wishlistOfPage(first), [first])
  return known.wishlist !== null && known.asked > since ? known.wishlist : first
}
