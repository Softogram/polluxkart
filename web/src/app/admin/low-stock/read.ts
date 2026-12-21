import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { isLow, type LowStockLimit, type LowVersion } from '@/lib/low-stock'
import { readStock } from '../products/read'

/**
 * At most this many versions on sale are looked at, so that the page comes in time: 50 parts from catalog
 * and 50 from inventory. The page says so when the shop has more.
 */
export const MOST_LOOKED_AT = 5000

/** Both addresses give at most 100 at once. */
const PART = 100

export interface LowStock {
  limit: LowStockLimit
  /** In the order of catalog. The page sorts them. */
  low: LowVersion[]
  /** Versions on sale that were looked at. */
  looked: number
  /** Whether more versions are on sale than were looked at. */
  isCut: boolean
}

/**
 * Every version on sale that runs low. Catalog knows which versions are on sale, and inventory their
 * numbers, and neither may ask the other. So this asks catalog for the versions on sale, part after part,
 * and inventory for the numbers of each part, while catalog already gives the next one.
 *
 * It starts from catalog, because a version that never had stock has no numbers in inventory at all, and
 * it is exactly the one that is out of stock.
 */
export async function readLowStock(): Promise<LowStock> {
  const limit = await unwrap(serverApi.GET('/api/v1/admin/inventory/low-stock-limit'))
  const low: LowVersion[] = []
  let looked = 0
  let part = await onSale(undefined)
  for (;;) {
    looked += part.items.length
    const goesOn = part.nextCursor != null && looked < MOST_LOOKED_AT
    const [numbers, next] = await Promise.all([
      readStock(part.items.map(({ sku }) => sku)),
      goesOn ? onSale(part.nextCursor ?? undefined) : undefined,
    ])
    const bySku = new Map(numbers.map((one) => [one.sku, one]))
    for (const version of part.items) {
      const found = bySku.get(version.sku)
      if (!found) throw new Error(`inventory gave no numbers for ${version.sku}`)
      if (isLow(found.available, limit.units)) {
        const { onHand, reserved, available } = found
        low.push({ ...version, onHand, reserved, available })
      }
    }
    if (!next) return { limit, low, looked, isCut: part.nextCursor != null }
    part = next
  }
}

function onSale(cursor: string | undefined) {
  return unwrap(
    serverApi.GET('/api/v1/admin/catalog/skus/on-sale', {
      params: { query: { cursor, size: PART } },
    }),
  )
}
