import type { Route } from 'next'
import { filtersIn } from '@/lib/filters'
import { paiseOf } from '@/lib/format'
import type { browserApi } from './browser'
import { unwrap } from './errors'
import type { components, paths } from './schema'

type Schemas = components['schemas']
export type Found = Schemas['ProductListSearch']
export type Offered = Schemas['ProductListFiltersView']
export type Spec = Schemas['ProductListSpec']
export type Order = NonNullable<
  NonNullable<paths['/api/v1/search']['get']['parameters']['query']>['sort']
>

/** What a list holds before anybody filters it: the products of a category or a brand, or what a search found. */
export type Place = { category: string } | { brand: string } | { search: string }

/** In the address of the page. Prices are in rupees there, because people type them. */
const EVERYWHERE = { country: '', minPrice: '', maxPrice: '', page: '1' }

type InAddress = Parameters<typeof filtersIn>[0]

/**
 * What was chosen, from the address of a page or from its form. What a list cannot be filtered by is left
 * out: products of different categories have no specification in common, a brand has only itself, and a category
 * has links to those inside it.
 */
export function chosenAt(place: Place, address: InAddress): URLSearchParams {
  return filtersIn(address, { ...EVERYWHERE, ...ownFilters(place) })
}

function ownFilters(place: Place): Record<string, string> {
  if ('search' in place) return { brand: '', category: '', sort: '' }
  if ('brand' in place) return { category: '', sort: 'newest' }
  return { brand: '', spec: '', sort: 'newest' }
}

/** The page that shows the list. */
export function pageOf(place: Place): Route {
  if ('search' in place) return '/search'
  return ('brand' in place ? `/brands/${place.brand}` : `/c/${place.category}`) as Route
}

/** The same page with these filters. */
export function addressOf(place: Place, filters?: URLSearchParams): Route {
  const search: [string, string][] = 'search' in place ? [['q', place.search]] : []
  const asked = new URLSearchParams([...search, ...(filters ?? [])])
  return asked.size === 0 ? pageOf(place) : `${pageOf(place)}?${asked}`
}

/** @param size how many products, when a page full of them is too many */
export async function findProducts(
  api: Pick<typeof browserApi, 'GET'>,
  place: Place,
  filters: URLSearchParams,
  size?: number,
): Promise<Found> {
  const query = { ...queryOf(filters), size }
  if ('search' in place) {
    const { search: q } = place
    return unwrap(api.GET('/api/v1/search', { params: { query: { q, ...query } } }))
  }
  const list = await unwrap(
    'brand' in place
      ? api.GET('/api/v1/brands/{slug}/products', {
          params: { path: { slug: place.brand }, query },
        })
      : api.GET('/api/v1/categories/{slug}/products', {
          params: { path: { slug: place.category }, query },
        }),
  )
  return { correctedTo: null, list }
}

/** The filters as the API reads them. */
function queryOf(filters: URLSearchParams) {
  const paise = (name: string) => {
    const typed = filters.get(name)
    return typed === null ? undefined : paiseOf(typed)
  }
  return {
    brand: filters.getAll('brand'),
    category: filters.getAll('category'),
    country: filters.getAll('country'),
    spec: filters.getAll('spec'),
    minPricePaise: paise('minPrice'),
    maxPricePaise: paise('maxPrice'),
    sort: (filters.get('sort') as Order | null) ?? undefined,
    page: Number(filters.get('page') ?? 1),
  }
}
