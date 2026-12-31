import type { Route } from 'next'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import type { SpecField } from '@/lib/category'
import { formatPaise } from '@/lib/format'
import { isLow } from '@/lib/low-stock'
import { choicesOf, type Product, type Sku } from '@/lib/product'
import type { StockNumbers } from '@/lib/stock'
import { CARDS, TABLE, TD, TD_NUMBER, TH, TH_NUMBER } from '../Look'

interface Props {
  product: Product
  /** What makes versions, such as the colour. */
  choices: SpecField[]
  /** In the order of the versions. */
  stock: StockNumbers[]
  /** Units that can still be sold, at which a version runs low, or null when it could not be read. */
  limit: number | null
}

/**
 * The versions of a product with their prices and stock: a table on a laptop, a card for each on a phone. Each
 * leads to its own page, to change it, and to its stock.
 */
export function Versions({ product, choices, stock, limit }: Props) {
  if (product.skus.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">
        None yet. A version is what a shopper buys, such as the black one, and it has the price.
      </p>
    )
  }
  const lines = product.skus.map((sku, place) => ({
    sku,
    name: choicesOf(sku, choices) || 'The only version',
    numbers: stock[place]!,
    change: `/admin/products/${product.id}/versions/${sku.id}` as Route,
    stockPage: `/admin/products/${product.id}/versions/${sku.id}/stock` as Route,
  }))
  return (
    <>
      <table className={TABLE}>
        <caption className="sr-only">{`Versions of ${product.name}`}</caption>
        <thead>
          <tr>
            <th scope="col" className={TH}>
              Version
            </th>
            {['MRP', 'Price', 'In the shop', 'Can be sold'].map((head) => (
              <th key={head} scope="col" className={TH_NUMBER}>
                {head}
              </th>
            ))}
            <th scope="col" className={TH}>
              Change
            </th>
          </tr>
        </thead>
        <tbody>
          {lines.map(({ sku, name, numbers, change, stockPage }) => (
            <tr key={sku.id}>
              <td className={TD}>
                <p className="font-medium wrap-anywhere">{name}</p>
                <p className="text-muted-foreground wrap-anywhere">
                  {sku.code}
                  {!sku.active && (
                    <>
                      {' '}
                      <Badge kind="secondary">Not sold</Badge>
                    </>
                  )}
                </p>
              </td>
              <td className={TD_NUMBER}>{formatPaise(sku.mrpPaise)}</td>
              <td className={`${TD_NUMBER} font-semibold`}>{formatPaise(sku.pricePaise)}</td>
              <td className={TD_NUMBER}>
                <p>{numbers.onHand}</p>
                {numbers.reserved > 0 && (
                  <p className="text-muted-foreground">{`${numbers.reserved} held`}</p>
                )}
              </td>
              <td className={TD_NUMBER}>
                <span className="inline-flex items-center gap-2">
                  <StockBadge available={numbers.available} limit={limit} />
                  {numbers.available}
                </span>
              </td>
              <td className={TD}>
                <ChangeLinks sku={sku} name={name} change={change} stockPage={stockPage} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <ul aria-label={`Versions of ${product.name}`} className={CARDS}>
        {lines.map(({ sku, name, numbers, change, stockPage }) => (
          <li key={sku.id} className="space-y-2 p-4 text-sm">
            <div className="flex flex-wrap items-baseline justify-between gap-x-3">
              <p className="font-semibold wrap-anywhere">{name}</p>
              <p className="font-semibold tabular-nums">{formatPaise(sku.pricePaise)}</p>
            </div>
            <p className="text-muted-foreground wrap-anywhere">
              {`${sku.code} · MRP ${formatPaise(sku.mrpPaise)}`}
              {!sku.active && (
                <>
                  {' '}
                  <Badge kind="secondary">Not sold</Badge>
                </>
              )}
            </p>
            <p className="flex flex-wrap items-center gap-2">
              {inStock(numbers)}
              <StockBadge available={numbers.available} limit={limit} />
            </p>
            <ChangeLinks sku={sku} name={name} change={change} stockPage={stockPage} />
          </li>
        ))}
      </ul>
    </>
  )
}

/** "Out of stock" or "Low", and nothing for a version that has enough. */
export function StockBadge({ available, limit }: { available: number; limit: number | null }) {
  if (available === 0) return <Badge kind="destructive">Out of stock</Badge>
  if (limit !== null && isLow(available, limit)) return <Badge kind="warning">Low</Badge>
  return null
}

function ChangeLinks(props: { sku: Sku; name: string; change: Route; stockPage: Route }) {
  const { name, change, stockPage } = props
  return (
    <span className="flex flex-wrap gap-x-4">
      <TextLink href={change} standsAlone>
        Change<span className="sr-only">{` ${name}`}</span>
      </TextLink>
      <TextLink href={stockPage} standsAlone>
        Stock<span className="sr-only">{` of ${name}`}</span>
      </TextLink>
    </span>
  )
}

/** Such as "10 in the shop, 2 held for orders, 8 can be sold." */
export function inStock({ onHand, reserved, available }: StockNumbers): string {
  if (onHand === 0) return 'None in the shop.'
  const held = reserved === 0 ? '' : `, ${reserved} held for orders`
  return `${onHand} in the shop${held}, ${available} can be sold.`
}
