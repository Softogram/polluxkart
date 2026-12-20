import type { Route } from 'next'

/** So many fit side by side, and the API takes no more. */
export const MOST = 4

/** The page that shows these products side by side. Each is known by the last part of its web address. */
export function comparisonOf(products: string[]): Route {
  const asked = new URLSearchParams(products.map((slug) => ['product', slug]))
  return asked.size === 0 ? '/compare' : `/compare?${asked}`
}

/** The products in the address of that page, in its order and each only once. */
export function productsIn({ product }: Record<string, string | string[] | undefined>): string[] {
  return [...new Set([product ?? []].flat())].filter((slug) => slug !== '')
}

/**
 * Whether products differ in something.
 *
 * @param values of each product. What nobody has told us is empty, and proves nothing.
 */
export function differ(values: (string | number)[][]): boolean {
  const known = values.filter((each) => each.length > 0)
  return new Set(known.map((each) => JSON.stringify(each))).size > 1
}
