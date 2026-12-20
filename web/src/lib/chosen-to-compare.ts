import { useSyncExternalStore } from 'react'
import type { components } from './api/schema'
import { MOST } from './compare'

export type Category = components['schemas']['ProductListCardCategory']

export interface Candidate {
  slug: string
  name: string
  category: Category
}

export interface Choice {
  /** All of them stand in it. Null when nothing is chosen. */
  category: Category | null
  /** The last part of the web address of each. */
  products: string[]
  /** What somebody ticked last, when it did not fit. */
  refused: { name: string; because: 'too many' | 'other category' } | null
}

const NOTHING: Choice = { category: null, products: [], refused: null }
const PLACE = 'compare'

let choice: Choice | null = null
const watchers = new Set<() => void>()

/**
 * What somebody has ticked in this tab of the browser. It is gone with the tab, and our server never hears of
 * it. Null until the page has arrived, because the server cannot know it.
 */
export function useChoice(): Choice | null {
  return useSyncExternalStore(watch, now, () => null)
}

/** Takes the product away when it is chosen already. What does not fit changes nothing, and says why. */
export function tick({ slug, name, category }: Candidate): void {
  const { products, category: chosen } = now()
  const refuse = (because: NonNullable<Choice['refused']>['because']) =>
    change({ ...now(), refused: { name, because } })

  if (products.includes(slug)) {
    choose(
      category,
      products.filter((one) => one !== slug),
    )
  } else if (chosen !== null && chosen.slug !== category.slug) refuse('other category')
  else if (products.length >= MOST) refuse('too many')
  else choose(category, [...products, slug])
}

/** These, in place of all that were chosen before. */
export function choose(category: Category | null, products: string[]): void {
  change({ category: products.length === 0 ? null : category, products, refused: null })
}

/** What did not fit on one page says nothing to somebody on the next one. */
export function forgetRefusal(): void {
  if (now().refused !== null) change({ ...now(), refused: null })
}

/** The back button can bring a page back as it was before somebody chose something else. */
export function readAgain(): void {
  choice = read()
  watchers.forEach((tell) => tell())
}

function now(): Choice {
  return (choice ??= read())
}

function change(next: Choice): void {
  choice = next
  try {
    sessionStorage.setItem(PLACE, JSON.stringify(next))
  } catch {
    // Somebody forbids their browser to keep anything. Then it is there until they load a page anew.
  }
  watchers.forEach((tell) => tell())
}

function read(): Choice {
  try {
    const kept = JSON.parse(sessionStorage.getItem(PLACE) ?? 'null') as Choice | null
    // An older copy of our website can have written something else.
    if (kept?.category?.slug && Array.isArray(kept.products)) return { ...kept, refused: null }
  } catch {
    // The same as above, or it is nothing that we wrote.
  }
  return NOTHING
}

function watch(tell: () => void) {
  watchers.add(tell)
  return () => watchers.delete(tell)
}
