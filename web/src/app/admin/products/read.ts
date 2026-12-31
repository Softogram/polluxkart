import { ApiError, unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'

/** A product with its category, whose specifications say what can be known about it. */
export async function readProduct(id: string) {
  const product = await unwrap(
    serverApi.GET('/api/v1/admin/catalog/products/{id}', { params: { path: { id } } }),
  )
  const { category, fields } = await unwrap(
    serverApi.GET('/api/v1/admin/catalog/categories/{id}', {
      params: { path: { id: product.category } },
    }),
  )
  return {
    product,
    category,
    /** What makes versions, such as the colour. */
    choices: fields.filter(({ variant }) => variant),
    /** What is the same for all versions. */
    facts: fields.filter(({ variant }) => !variant),
  }
}

/** All that a product can have. */
export async function readCategoriesAndBrands() {
  const [categories, brands] = await Promise.all([
    unwrap(serverApi.GET('/api/v1/admin/catalog/categories')),
    unwrap(serverApi.GET('/api/v1/admin/catalog/brands')),
  ])
  return { categories: categories.items, brands: brands.items }
}

/** The numbers of these versions, in the same order. A version that never had stock has zeros. */
export async function readStock(skus: string[]) {
  if (skus.length === 0) return []
  const { items } = await unwrap(
    serverApi.GET('/api/v1/admin/inventory/stock', { params: { query: { sku: skus } } }),
  )
  return items
}

/** One page of the history of a version, newest first, and the names of whoever made its changes. */
export async function readHistory(sku: string, cursor: string | undefined) {
  const page = await unwrap(
    serverApi.GET('/api/v1/admin/inventory/stock/{sku}/movements', {
      params: { path: { sku }, query: { cursor } },
    }),
  )
  const admins = [...new Set(page.items.flatMap(({ admin }) => (admin ? [admin] : [])))]
  const names =
    admins.length === 0
      ? []
      : (
          await unwrap(
            serverApi.GET('/api/v1/admin/users/names', { params: { query: { id: admins } } }),
          )
        ).items
  return { ...page, names: new Map(names.map(({ id, name }) => [id, name])) }
}

/**
 * The units at which a version runs low, for its badge, or null when the API could not say: the page shows its
 * numbers without "Low" then, and stands anyway.
 */
export async function readLimitIfAny(): Promise<number | null> {
  try {
    return (await unwrap(serverApi.GET('/api/v1/admin/inventory/low-stock-limit'))).units
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    console.error(error)
    return null
  }
}
