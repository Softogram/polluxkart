import { ApiError, unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import type { Category } from '@/lib/category'
import type { ShownCategory } from '@/lib/shown-categories'

/** The shop's list, or null when it could not come: the admin's list stands without it. */
export async function shownIfAny(): Promise<ShownCategory[] | null> {
  try {
    return (await unwrap(serverApi.GET('/api/v1/categories'))).items
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    console.error(error)
    return null
  }
}

/** Products on sale in it, and in those inside it for one at the top, as the shop counts them. */
export function onSaleIn(category: Category, shown: ShownCategory[] | null): string {
  if (shown === null) return 'Not known'
  const top = shown.find(({ slug }) => slug === category.slug)
  if (top) return top.products.toLocaleString('en-IN')
  const inside = shown.flatMap((one) => one.inside).find(({ slug }) => slug === category.slug)
  return (inside?.products ?? 0).toLocaleString('en-IN')
}
