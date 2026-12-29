import type { Metadata } from 'next'
import type { ReactNode } from 'react'
import { ProductList } from '@/components/product/ProductList'
import { PageFailed } from '@/components/states/PageFailed'
import { WhatWeSell } from '@/components/store/CategoryButtons'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { addressOf, chosenAt, findProducts } from '@/lib/api/product-list'
import { serverApi } from '@/lib/api/server'
import { filtersIn } from '@/lib/filters'
import { ratingsOf } from '@/lib/reviews'
import { searchedText } from '@/lib/search'
import { SHOP_NAME } from '@/lib/shop'
import { shownCategories, type ShownCategory } from '@/lib/shown-categories'

type Props = PageProps<'/search'>

async function searchIn({ searchParams }: Props) {
  const address = await searchParams
  const search = searchedText(filtersIn(address, { q: '' }).get('q'))
  return { search, filters: chosenAt({ search }, address) }
}

export async function generateMetadata(props: Props): Promise<Metadata> {
  const { search } = await searchIn(props)
  return {
    title: search === '' ? 'Search' : `Results for “${search}”`,
    description: `Search ${SHOP_NAME} for a product, a brand or a model number.`,
  }
}

/**
 * What strangers type has no end, so results are not kept: they would push pages out of the memory that
 * everybody needs. And the API hears who asks, so that nobody can search without a limit.
 */
export default async function SearchPage(props: Props) {
  const { search, filters } = await searchIn(props)
  const place = { search }
  let found = null
  let categories: ShownCategory[] = []
  try {
    if (search !== '') {
      found = await findProducts(serverApi, place, filters)
      // Without the filters there may be something, and with them nobody can tell.
      if (found.list.totalItems === 0 && filters.size === 0) found = null
    }
    if (found === null) categories = await shownCategories()
  } catch (error) {
    return <PageFailed error={error} page={addressOf(place, filters)} />
  }

  if (found === null) {
    return (
      <Frame title={search === '' ? 'Search' : `Nothing found for “${search}”`}>
        <p>
          {search === ''
            ? 'Type a name, a brand or a model number at the top of the page.'
            : 'Try fewer words, only the brand, or the model number.'}
        </p>
        <WhatWeSell categories={categories} />
      </Frame>
    )
  }
  const { correctedTo, list } = found
  const ratings = await ratingsOf(list.items, { isKept: false })
  return (
    <Frame title={`Results for “${correctedTo ?? search}”`}>
      {correctedTo != null && (
        <p className="break-words">
          Nothing fits “{search}”, so these are the results for “{correctedTo}”.
        </p>
      )}
      <ProductList place={place} filters={filters} list={list} ratings={ratings} />
    </Frame>
  )
}

function Frame({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className={`${PAGE_WIDTH} space-y-6 py-8`}>
      <h1 className="text-2xl font-bold break-words">{title}</h1>
      {children}
    </main>
  )
}
