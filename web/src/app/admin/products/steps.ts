import type { Route } from 'next'
import type { SpecField } from '@/lib/category'
import type { Product } from '@/lib/product'

/*
 * A new product is entered in five steps (look B of #425, step by step, #426). It is a draft from the first
 * step on, and only admins see it. Each step is a page of its own, and the draft's own page is the last one.
 */

/** In their order. `page` is the part of the address after `/admin/products/<id>`. */
export const STEPS = [
  { name: 'About it', page: '/edit', onward: 'Save, and go on to the versions' },
  { name: 'Versions and prices', page: '/versions', onward: 'Go on to the pictures' },
  { name: 'Pictures', page: '/pictures', onward: 'Save, and go on to the specifications' },
  { name: 'Specifications', page: '/specifications', onward: 'Save, and go on to the last step' },
  { name: 'Check and sell', page: '', onward: '' },
] as const

export type Step = 0 | 1 | 2 | 3 | 4

/** The page of one step of a product. */
export const stepAddress = (id: string, step: Step): Route =>
  `/admin/products/${id}${STEPS[step].page}` as Route

/** Where "Save and stop here" leads: the drafts, where this one waits for another day. */
export const DRAFTS: Route = '/admin/products?status=DRAFT'

/**
 * Where the versions of a product stand: step 2 for a draft, the product's page for any other. Here and not in
 * a form, because pages on the server need it too.
 */
export const versionsOf = (product: Product): Route =>
  (product.status === 'DRAFT'
    ? `/admin/products/${product.id}/versions`
    : `/admin/products/${product.id}`) as Route

/** What the law asks to know about a product before it is sold: the part of step 1 that it cannot go without. */
const ABOUT_IT: Product['missing'] = ['HSN_CODE', 'GST_RATE', 'COUNTRY_OF_ORIGIN', 'MAKER']

/** The specifications that have a value, of those that the category asks about the whole product. */
export const knownOf = (product: Product, facts: SpecField[]): number =>
  facts.filter(({ id }) => product.specifications.some(({ field }) => field === id)).length

/**
 * A step is done when the part of the product that it enters is complete, wherever the admin stands now: a draft
 * may be left with step 3 done and step 2 not. The last step is done when the product is on sale.
 */
export function isDone(step: Step, product: Product, facts: SpecField[]): boolean {
  const { missing } = product
  switch (step) {
    case 0:
      return !missing.some((what) => ABOUT_IT.includes(what))
    case 1:
      return !missing.includes('VERSION')
    case 2:
      return !missing.includes('PICTURE')
    case 3:
      return knownOf(product, facts) === facts.length
    case 4:
      return product.status === 'PUBLISHED'
  }
}

/** The first step whose part is not complete, which "Check and sell" leads to, or null when nothing is missing. */
export function firstMissing(product: Product): Step | null {
  const steps: Step[] = [0, 1, 2]
  return steps.find((step) => !isDone(step, product, [])) ?? null
}
