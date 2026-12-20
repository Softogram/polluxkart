import type { Metadata, Route } from 'next'
import type { ReactNode } from 'react'
import { ProductGrid } from '@/components/product/ProductCard'
import { PageFailed } from '@/components/states/PageFailed'
import { NoMatches } from '@/components/states/States'
import { CategoryButtons } from '@/components/store/CategoryButtons'
import { Pages } from '@/components/ui/Pages'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { filtersIn } from '@/lib/filters'
import { searchedText } from '@/lib/search'
import { shownCategories, type ShownCategory } from '@/lib/shown-categories'
import { FILTERS, inWords, queryOf, SearchFilters } from './SearchFilters'

type Props = PageProps<'/search'>

async function searchIn({ searchParams }: Props) {
  const filters = filtersIn(await searchParams, { q: '', page: '1', ...FILTERS })
  const text = searchedText(filters.get('q'))
  filters.delete('q')
  return { text, filters }
}

export async function generateMetadata(props: Props): Promise<Metadata> {
  const { text } = await searchIn(props)
  return {
    title: text === '' ? 'Search' : `Results for “${text}”`,
    description: 'Search PolluxKart for a product, a brand or a model number.',
  }
}

/**
 * What strangers type has no end, so results are not kept: they would push pages out of the memory that
 * everybody needs. And the API hears who asks, so that nobody can search without a limit.
 */
export default async function SearchPage(props: Props) {
  const { text, filters } = await searchIn(props)
  const addressOf = (page?: number) => {
    const address = new URLSearchParams([['q', text], ...filters])
    if (page !== undefined) address.set('page', String(page))
    return `/search?${address}` as Route
  }
  const query = { q: text, ...queryOf(filters), page: Number(filters.get('page') ?? 1) }
  let found = null
  let categories: ShownCategory[] = []
  try {
    if (text !== '') {
      found = await unwrap(serverApi.GET('/api/v1/search', { params: { query } }))
      // Without the filters there may be something, and with them nobody can tell.
      if (found.list.totalItems === 0 && filters.size === 0) found = null
    }
    if (found === null) categories = await shownCategories()
  } catch (error) {
    return <PageFailed error={error} page={addressOf()} />
  }

  if (found === null) {
    return (
      <Frame title={text === '' ? 'Search' : `Nothing found for “${text}”`}>
        <p>
          {text === ''
            ? 'Type a name, a brand or a model number at the top of the page.'
            : 'Try fewer words, only the brand, or the model number.'}
        </p>
        <CategoryButtons categories={categories} />
      </Frame>
    )
  }
  const { correctedTo, list } = found
  return (
    <Frame title={`Results for “${correctedTo ?? text}”`}>
      {correctedTo != null && (
        <p className="break-words">
          Nothing fits “{text}”, so these are the results for “{correctedTo}”.
        </p>
      )}
      <SearchFilters text={text} filters={filters} offered={list.filters} />
      {list.items.length === 0 ? (
        <NoMatches
          filters={inWords(filters, list.filters)}
          withoutFilters={`/search?${new URLSearchParams({ q: text })}`}
        />
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            {list.totalItems === 1 ? 'One product' : `${list.totalItems} products`}. Prices include
            all taxes.
          </p>
          <ProductGrid products={list.items} />
          <Pages page={list.page} last={list.totalPages} addressOf={addressOf} />
        </>
      )}
    </Frame>
  )
}

function Frame({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className="mx-auto max-w-5xl space-y-6 px-4 py-8">
      <h1 className="text-2xl font-bold break-words">{title}</h1>
      {children}
    </main>
  )
}
