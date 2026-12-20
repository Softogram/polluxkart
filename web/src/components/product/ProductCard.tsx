import { Badge } from '@/components/ui/Badge'
import type { components } from '@/lib/api/schema'
import { countryName } from '@/lib/country'
import { formatPaise } from '@/lib/format'
import { ProductPicture } from './ProductPicture'

type Card = components['schemas']['ProductListCard']

interface GridProps {
  products: Card[]
  /** Of the names: h2, or h3 when the products have a heading of their own. */
  heading?: 'h2' | 'h3'
  /** These products are the first thing to look at, so the browser gets the first picture at once. */
  first?: boolean
  /** On a laptop something stands beside them, such as filters. */
  isNarrow?: boolean
}

/** Products side by side: two on a phone, three or four on a laptop. */
export function ProductGrid({ products, heading, first = false, isNarrow = false }: GridProps) {
  return (
    <ul className={`grid grid-cols-2 gap-4 sm:grid-cols-3 ${isNarrow ? '' : 'lg:grid-cols-4'}`}>
      {products.map((product, place) => (
        <li key={product.slug}>
          <ProductCard product={product} heading={heading} first={first && place === 0} />
        </li>
      ))}
    </ul>
  )
}

interface CardProps extends Pick<GridProps, 'heading' | 'first'> {
  product: Card
}

/** One product in a list. Every number comes from the API. */
export function ProductCard({ product, heading: Name = 'h2', first }: CardProps) {
  const { name, brand, picture, countryOfOrigin } = product
  return (
    <article className="flex h-full flex-col gap-3 rounded-lg border border-border bg-card p-3 sm:p-4">
      <ProductPicture
        files={picture.files}
        alt={picture.alt}
        sizes="(min-width: 1024px) 25vw, (min-width: 640px) 33vw, 50vw"
        first={first}
        className="w-full"
      />
      <div className="space-y-1">
        <p className="text-xs tracking-wide text-muted-foreground uppercase">{brand}</p>
        <Name className="line-clamp-2 font-body text-sm font-medium break-words">{name}</Name>
        <Price product={product} />
        <p className="text-xs text-muted-foreground">Origin: {countryName(countryOfOrigin)}</p>
      </div>
    </article>
  )
}

function Price({ product }: { product: Card }) {
  const { pricePaise, severalPrices, mrpPaise, discountPercent } = product
  return (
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
      {discountPercent > 0 && <Badge kind="secondary">{discountPercent}% off</Badge>}
    </div>
  )
}
