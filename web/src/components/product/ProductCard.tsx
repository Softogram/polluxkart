import Link from 'next/link'
import { AddToCart } from '@/components/cart/AddToCart'
import { CardStars } from '@/components/review/Stars'
import { Badge } from '@/components/ui/Badge'
import { buttonStyle } from '@/components/ui/Button'
import type { components } from '@/lib/api/schema'
import { countryName } from '@/lib/country'
import { formatPaise } from '@/lib/format'
import { pageOfProduct } from '@/lib/product-page'
import type { Rating } from '@/lib/review-words'
import type { Ratings } from '@/lib/reviews'
import { CompareBox } from './CompareBox'
import { ProductPicture } from './ProductPicture'
import { WishlistHeart } from './WishlistHeart'

type Card = components['schemas']['ProductListCard']

interface GridProps {
  products: Card[]
  /** From `ratingsOf`, one question for all products. Never left out, so that no list forgets its stars. */
  ratings: Ratings
  /**
   * What somebody has chosen in the list, such as "colour:Blue". The price on a card is that of the blue one, so
   * the card leads to the blue one too.
   */
  choices?: string[]
  /** Of the names: h2, or h3 when the products have a heading of their own. */
  heading?: 'h2' | 'h3'
  /** These products are the first thing to look at, so the browser gets the first picture at once. */
  first?: boolean
  /** On a laptop something stands beside them, such as filters. */
  isNarrow?: boolean
}

/** Products side by side: two on a phone, three or four on a laptop. */
export function ProductGrid({
  products,
  ratings,
  choices,
  heading,
  first = false,
  isNarrow = false,
}: GridProps) {
  return (
    <ul className={`grid grid-cols-2 gap-4 sm:grid-cols-3 ${isNarrow ? '' : 'lg:grid-cols-4'}`}>
      {products.map((product, place) => (
        <li key={product.slug}>
          <ProductCard
            product={product}
            rating={ratings.get(product.id)}
            choices={choices}
            heading={heading}
            first={first && place === 0}
          />
        </li>
      ))}
    </ul>
  )
}

interface CardProps extends Pick<GridProps, 'choices' | 'heading' | 'first'> {
  product: Card
  /** Undefined without a published review. The card then has no star, no 0 and no "no reviews". */
  rating: Rating | undefined
}

/** One product in a list. Every number comes from the API. */
export function ProductCard({ product, rating, choices, heading: Name = 'h2', first }: CardProps) {
  const { slug, name, brand, category, picture, countryOfOrigin, onlyVersion } = product
  return (
    <article className="relative flex h-full flex-col gap-3 rounded-lg border border-border bg-card p-3 hover-lift sm:p-4">
      <ProductPicture
        files={picture.files}
        alt={picture.alt}
        sizes="(min-width: 1024px) 25vw, (min-width: 640px) 33vw, 50vw"
        first={first}
        className="w-full"
      />
      <div className="space-y-1">
        <p className="text-xs tracking-wide text-muted-foreground uppercase">{brand}</p>
        <Name className="line-clamp-2 font-body text-sm font-medium break-words">
          {/* The whole card can be pressed, and a screen reader says only the name. */}
          <Link
            href={pageOfProduct(slug, choices)}
            prefetch={false}
            className="after:absolute after:inset-0"
          >
            {name}
          </Link>
        </Name>
        {rating && <CardStars rating={rating} />}
        <Price product={product} />
        <p className="text-xs text-muted-foreground">Origin: {countryName(countryOfOrigin)}</p>
      </div>
      {/* Above the link, which fills the whole card. */}
      <div className="relative mt-auto space-y-2 self-start">
        {onlyVersion ? (
          // With one version, the price of the card is the price of that version.
          <AddToCart sku={onlyVersion} priceSeenPaise={product.pricePaise} name={name} isSmall />
        ) : (
          // A card cannot know which of several versions the shopper wants.
          <Link
            href={pageOfProduct(slug, choices)}
            prefetch={false}
            className={buttonStyle({ kind: 'outline' })}
          >
            Choose a version <span className="sr-only">of {name}</span>
          </Link>
        )}
        <CompareBox slug={slug} name={name} category={category} />
      </div>
      {/* Over the corner of the picture. After the link in the page, so that it stands above the link's cover. */}
      <WishlistHeart product={product.id} name={name} isOnCard />
    </article>
  )
}

interface PriceProps {
  product: Card
  /** On a coloured ground the usual grey is too faint, and the badge would not be seen. */
  isOnColour?: boolean
}

export function Price({ product, isOnColour = false }: PriceProps) {
  const { pricePaise, severalPrices, mrpPaise, discountPercent } = product
  return (
    <div className="flex flex-wrap items-center gap-x-2">
      <p className="font-heading text-lg font-bold">
        {severalPrices && <span className="font-body text-sm font-normal">From </span>}
        {formatPaise(pricePaise)}
      </p>
      {mrpPaise > pricePaise && (
        <p
          className={`text-xs ${isOnColour ? 'text-secondary-foreground' : 'text-muted-foreground'}`}
        >
          MRP <s>{formatPaise(mrpPaise)}</s>
        </p>
      )}
      {discountPercent > 0 && (
        <Badge kind={isOnColour ? 'outline' : 'secondary'}>{discountPercent}% off</Badge>
      )}
    </div>
  )
}
