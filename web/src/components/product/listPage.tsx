import 'server-only'
import type { Metadata } from 'next'
import type { ReactNode } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { catalogApi, type Tag } from '@/lib/api/catalog'
import { ApiError } from '@/lib/api/errors'
import { addressOf, chosenAt, findProducts, type Place } from '@/lib/api/product-list'
import { serverApi } from '@/lib/api/server'
import { ratingsOf } from '@/lib/reviews'
import { SHOP_NAME } from '@/lib/shop'
import { ProductList } from './ProductList'

/** The page of a category or a brand. Search engines list both, unlike what somebody searched for. */
interface ListPage {
  place: Exclude<Place, { search: string }>
  name: string
  address: PageProps<'/c/[slug]'>['searchParams']
}

/** Search engines list each page of the list, and none with a filter: there is no end to them. */
export async function metadataOfList({ place, name, address }: ListPage): Promise<Metadata> {
  const filters = chosenAt(place, await address)
  const isFiltered = [...filters.keys()].some((filter) => filter !== 'page')
  const page = isFiltered ? null : filters.get('page')
  return {
    title: page ? `${name}, page ${page}` : name,
    description: `${name} from ${SHOP_NAME}, a family business in India. Every price includes GST, and every order comes with a GST invoice.`,
    alternates: { canonical: addressOf(place, isFiltered ? undefined : filters) },
    robots: isFiltered ? { index: false, follow: true } : undefined,
  }
}

/** @param above what stands between the name and the products */
export async function listPage({
  place,
  name,
  address,
  above,
}: ListPage & { above?: ReactNode }): Promise<ReactNode> {
  const filters = chosenAt(place, await address)
  // Anybody can write endless filters into an address. Kept, they would push out what everybody needs.
  const isKept = filters.size === 0
  const tag: Tag = 'brand' in place ? `brand:${place.brand}` : `category:${place.category}`
  let list
  try {
    ;({ list } = await findProducts(isKept ? catalogApi(tag) : serverApi, place, filters))
  } catch (error) {
    // Search engines must see that a page of theirs failed.
    if (isKept && !(error instanceof ApiError && error.status === 404)) throw error
    return <PageFailed error={error} page={addressOf(place, filters)} />
  }

  const ratings = await ratingsOf(list.items, { isKept })

  return (
    <main className={`${PAGE_WIDTH} space-y-6 py-8`}>
      <h1 className="text-2xl font-bold break-words">{name}</h1>
      {above}
      <ProductList place={place} filters={filters} list={list} ratings={ratings} />
    </main>
  )
}
