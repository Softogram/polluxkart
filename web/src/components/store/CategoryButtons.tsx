import { CategoryLink } from './CategoryLink'

interface Props {
  categories: { slug: string; name: string }[]
}

/** Links that look like buttons, but a long name goes on in a second line. */
export function CategoryButtons({ categories }: Props) {
  return (
    <ul className="flex flex-wrap gap-3">
      {categories.map((category) => (
        <li key={category.slug}>
          <CategoryLink
            category={category}
            className="inline-flex min-h-11 items-center rounded-md border border-input px-4 py-2 text-sm font-medium break-words shadow-sm transition-colors hover:bg-accent hover:text-accent-foreground"
          />
        </li>
      ))}
    </ul>
  )
}

/** For somebody who found nothing. Nothing when the shop has no categories. */
export function WhatWeSell({ categories }: Props) {
  if (categories.length === 0) return null
  return (
    <section aria-labelledby="categories" className="space-y-3">
      <h2 id="categories" className="text-lg font-semibold">
        Or look at what we sell
      </h2>
      <CategoryButtons categories={categories} />
    </section>
  )
}
