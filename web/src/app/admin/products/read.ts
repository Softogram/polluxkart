import { unwrap } from '@/lib/api/errors'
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
