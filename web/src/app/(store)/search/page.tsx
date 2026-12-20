import type { Metadata, Route } from 'next'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { ProductGrid } from '@/components/product/ProductCard'
import { PageFailed } from '@/components/states/PageFailed'
import { NoMatches } from '@/components/states/States'
import { LONGEST_SEARCH, SearchBox } from '@/components/store/SearchBox'
import { buttonStyle } from '@/components/ui/Button'
import { Pages } from '@/components/ui/Pages'
import { catalogApi } from '@/lib/api/catalog'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { filtersIn } from '@/lib/filters'
import { FILTERS, inWords, queryOf, SearchFilters } from './SearchFilters'

type Props = PageProps<'/search'>

async function searchIn({ searchParams }: Props) {
  const filters = filtersIn(await searchParams, { q: '', page: '1', ...FILTERS })
  // The end may fall into the middle of an emoji, and half of one cannot stand in an address.
  const text = (filters.get('q') ?? '').trim().slice(0, LONGEST_SEARCH).toWellFormed()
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
  let categories: { slug: string; name: string }[] = []
  try {
    if (text !== '') {
      found = await unwrap(serverApi.GET('/api/v1/search', { params: { query } }))
      // Without the filters there may be something, and with them nobody can tell.
      if (found.list.totalItems === 0 && filters.size === 0) found = null
    }
    if (found === null) {
      const all = await unwrap(catalogApi('search').GET('/api/v1/categories'))
      categories = all.items
    }
  } catch (error) {
    return <PageFailed error={error} page={addressOf()} />
  }

  if (found === null) {
    return (
      <Frame title={text === '' ? 'Search' : `Nothing found for “${text}”`} text={text}>
        {text !== '' && <p>Try fewer words, only the brand, or the model number.</p>}
        <Categories categories={categories} />
      </Frame>
    )
  }
  const { correctedTo, list } = found
  return (
    <Frame title={`Results for “${correctedTo ?? text}”`} text={text}>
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

/** Until the shop has its header (#118), the search box stands on the page. */
function Frame({ title, text, children }: { title: string; text: string; children: ReactNode }) {
  return (
    <main className="mx-auto max-w-5xl space-y-6 px-4 py-8">
      <h1 className="text-2xl font-bold break-words">{title}</h1>
      <SearchBox text={text} />
      {children}
    </main>
  )
}

/** The search knows the names of the categories, so it can show one until they have pages (#112). */
function Categories({ categories }: { categories: { slug: string; name: string }[] }) {
  if (categories.length === 0) return null
  return (
    <section aria-labelledby="categories" className="space-y-3">
      <h2 id="categories" className="text-lg font-semibold">
        Or look at what we sell
      </h2>
      <ul className="flex flex-wrap gap-3">
        {categories.map(({ slug, name }) => (
          <li key={slug}>
            <Link
              href={`/search?${new URLSearchParams({ q: name })}`}
              className={buttonStyle({ kind: 'outline' })}
            >
              {name}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
