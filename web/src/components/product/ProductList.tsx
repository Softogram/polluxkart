import { SlidersHorizontal } from 'lucide-react'
import { redirect } from 'next/navigation'
import { ChosenFilters } from '@/components/states/ChosenFilters'
import { NoMatches } from '@/components/states/States'
import { SidePanel } from '@/components/store/SidePanel'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { addressOf, type Found, type Offered, type Place } from '@/lib/api/product-list'
import { countryName } from '@/lib/country'
import { formatPaise, paiseOf } from '@/lib/format'
import { choiceInWords } from '@/lib/product'
import type { Ratings } from '@/lib/reviews'
import { ListFilters } from './ListFilters'
import { ProductGrid } from './ProductCard'

interface Props {
  place: Place
  filters: URLSearchParams
  list: Found['list']
  /** The stars of its products, from `ratingsOf`. */
  ratings: Ratings
}

/** The products of a category or a search, with their filters: beside them on a laptop, in a panel on a phone. */
export function ProductList({ place, filters, list, ratings }: Props) {
  // The link is from a time when there were more products.
  if (list.items.length === 0 && list.totalItems > 0) redirect(addressOf(place, changed(filters)))

  const chosen = inWords(place, filters, list.filters)
  const cleared = addressOf(
    place,
    changed(filters, (all) => chosen.forEach(({ name }) => all.delete(name))),
  )
  const isEmpty = list.totalItems === 0
  return (
    <div className="grid items-start gap-6 lg:grid-cols-4 lg:gap-8">
      <SidePanel
        // Another search begins with an empty form.
        key={addressOf(place)}
        title="Filter and sort"
        button={
          <>
            <SlidersHorizontal aria-hidden />
            Filter and sort{chosen.length > 0 && ` (${chosen.length})`}
          </>
        }
        kind="outline"
        staysOnLaptop
      >
        <ListFilters place={place} filters={filters} list={list} />
      </SidePanel>
      <div className="min-w-0 space-y-4 lg:col-span-3">
        {!isEmpty && chosen.length > 0 && (
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <ChosenFilters filters={chosen} />
            {chosen.length > 1 && (
              <p className="text-sm">
                <TextLink href={cleared} replace scroll={false} prefetch={false} standsAlone>
                  Clear filters
                </TextLink>
              </p>
            )}
          </div>
        )}
        {/* A screen reader says it when the filters change. */}
        <p role="status" className={isEmpty ? 'sr-only' : 'text-sm text-muted-foreground'}>
          {isEmpty ? 'No products' : `${countOf(list.totalItems)}. Prices include all taxes.`}
        </p>
        {isEmpty ? (
          <NoMatches filters={chosen} withoutFilters={cleared} />
        ) : (
          <>
            <ProductGrid
              products={list.items}
              ratings={ratings}
              choices={filters.getAll('spec')}
              isNarrow
              first
            />
            <Pages
              page={list.page}
              last={list.totalPages}
              addressOf={(page) =>
                addressOf(
                  place,
                  changed(filters, (all) => page > 1 && all.set('page', String(page))),
                )
              }
            />
          </>
        )}
      </div>
    </div>
  )
}

const countOf = (products: number) => (products === 1 ? 'One product' : `${products} products`)

/** What was chosen leads to another list, which begins at its first page. */
function changed(filters: URLSearchParams, change?: (all: URLSearchParams) => unknown) {
  const all = new URLSearchParams(filters)
  all.delete('page')
  change?.(all)
  return all
}

/** What was chosen, for somebody who wants to take it back. Anybody can write an address, so it may be nonsense. */
function inWords(place: Place, filters: URLSearchParams, offered: Offered) {
  const each = (name: string, textOf: (value: string) => string) =>
    filters.getAll(name).map((value) => ({
      name,
      text: textOf(value),
      without: addressOf(
        place,
        changed(filters, (all) => all.delete(name, value)),
      ),
    }))
  const nameIn = (all: { slug: string; name: string }[]) => (slug: string) =>
    all.find((one) => one.slug === slug)?.name ?? slug
  return [
    ...each('brand', nameIn(offered.brands)),
    ...each('category', nameIn(offered.categories)),
    // The name of a country that does not exist is an error.
    ...each('country', (code) =>
      offered.countries.some(({ value }) => value === code) ? countryName(code) : code,
    ),
    ...each('spec', (text) => {
      const [key, value] = [text.slice(0, text.indexOf(':')), text.slice(text.indexOf(':') + 1)]
      const spec = offered.specs.find((one) => one.key === key)
      return spec ? `${spec.label}: ${choiceInWords(spec, value)}` : text
    }),
    ...each('minPrice', (typed) => `From ${formatPaise(paiseOf(typed))}`),
    ...each('maxPrice', (typed) => `Up to ${formatPaise(paiseOf(typed))}`),
  ]
}
