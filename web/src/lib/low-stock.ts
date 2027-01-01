import type { components } from '@/lib/api/schema'

type Schemas = components['schemas']

/** What "low" means for the whole shop, with the version that a change sends back. */
export type LowStockLimit = Schemas['LowStockLimitView']

/** A version on sale that runs low, with its numbers. */
export interface LowVersion {
  sku: string
  code: string
  product: string
  productName: string
  /** Such as "Black, 128 GB", or empty for a product with one version. */
  choices: string
  onHand: number
  reserved: number
  /** What shoppers can still buy. */
  available: number
  /** The first picture that shows the version, else the first of its product (#426). */
  picture?: Schemas['ProductAdminThumbnail'] | null
}

/**
 * A version runs low when what shoppers can still buy is the limit or fewer. The API publishes StockLow by
 * the same rule (`LowStockLimit.isLow` in `api/inventory`).
 */
export const isLow = (available: number, limit: number): boolean => available <= limit

/** The orders of the list, as they stand in the address, the first one when it says none. */
export const ORDERS = {
  fewest: 'Fewest first',
  name: 'By name',
} as const

export type Order = keyof typeof ORDERS

export const orderIn = (value: string | null): Order =>
  value !== null && Object.hasOwn(ORDERS, value) ? (value as Order) : 'fewest'

const byText = (one: string, other: string) => one.localeCompare(other, 'en-IN')

/**
 * Fewest first puts what is out of stock at the top. Both orders end with the code and the id, so the
 * pages never shuffle.
 */
export function sorted(versions: readonly LowVersion[], order: Order): LowVersion[] {
  const byName = (one: LowVersion, other: LowVersion) =>
    byText(one.productName, other.productName) ||
    byText(one.choices, other.choices) ||
    byText(one.code, other.code) ||
    byText(one.sku, other.sku)
  return [...versions].sort((one, other) =>
    order === 'fewest' ? one.available - other.available || byName(one, other) : byName(one, other),
  )
}

/** Such as "Galaxy A56 (Black, 128 GB)", or "USB-C cable" for a product with one version. */
export const nameOf = ({ productName, choices }: Pick<LowVersion, 'productName' | 'choices'>) =>
  choices ? `${productName} (${choices})` : productName

/** Such as "2 versions are out of stock, and 3 more run low." */
export function summaryOf(versions: readonly LowVersion[]): string {
  const out = versions.filter(({ available }) => available === 0).length
  const low = versions.length - out
  const outOfStock = out === 1 ? 'One version is out of stock' : `${out} versions are out of stock`
  if (low === 0) return `${outOfStock}.`
  if (out === 0) return low === 1 ? 'One version runs low.' : `${low} versions run low.`
  return `${outOfStock}, and ${low} more ${low === 1 ? 'runs' : 'run'} low.`
}

/** Such as "3 or fewer", or "none" for a limit of 0. */
export const fewerThan = (limit: number): string => (limit === 0 ? 'none' : `${limit} or fewer`)
