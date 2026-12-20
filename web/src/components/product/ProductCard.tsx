import { Badge } from '@/components/ui/Badge'
import type { components } from '@/lib/api/schema'
import { countryName } from '@/lib/country'
import { formatPaise } from '@/lib/format'
import { ProductPicture } from './ProductPicture'

type Card = components['schemas']['ProductListCard']

/** Products side by side: two on a phone, four on a laptop. */
export function ProductGrid({ products }: { products: Card[] }) {
  return (
    <ul className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
      {products.map((product) => (
        <li key={product.slug}>
          <ProductCard product={product} />
        </li>
      ))}
    </ul>
  )
}

/** One product in a list. Every number comes from the API. */
export function ProductCard({ product }: { product: Card }) {
  const { name, brand, picture, countryOfOrigin } = product
  return (
    <article className="flex h-full flex-col gap-3 rounded-lg border border-border bg-card p-3 sm:p-4">
      <ProductPicture
        files={picture.files}
        alt={picture.alt}
        sizes="(min-width: 1024px) 25vw, (min-width: 640px) 33vw, 50vw"
        className="w-full"
      />
      <div className="space-y-1">
        <p className="text-xs tracking-wide text-muted-foreground uppercase">{brand}</p>
        <h2 className="line-clamp-2 font-body text-sm font-medium break-words">{name}</h2>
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
