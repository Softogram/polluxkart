import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { ProductList } from '@/components/product/ProductList'
import { PageFailed } from '@/components/states/PageFailed'
import { CategoryButtons } from '@/components/store/CategoryButtons'
import { catalogApi } from '@/lib/api/catalog'
import { ApiError } from '@/lib/api/errors'
import { addressOf, chosenAt, findProducts } from '@/lib/api/product-list'
import { serverApi } from '@/lib/api/server'
import { shownCategories, type ShownCategory } from '@/lib/shown-categories'

type Props = PageProps<'/c/[slug]'>

/** The categories are kept, so an address that somebody made up costs the API nothing. */
async function categoryIn({ params }: Props): Promise<ShownCategory> {
  const { slug } = await params
  const all = await shownCategories()
  return (
    all
      .flatMap((top) => [top, ...top.inside.map((inner) => ({ ...inner, inside: [] }))])
      .find((category) => category.slug === slug) ?? notFound()
  )
}

/** Search engines list each page of the category, and none with a filter: there is no end to them. */
export async function generateMetadata(props: Props): Promise<Metadata> {
  const { slug, name } = await categoryIn(props)
  const place = { category: slug }
  const filters = chosenAt(place, await props.searchParams)
  const isFiltered = [...filters.keys()].some((filter) => filter !== 'page')
  const page = isFiltered ? null : filters.get('page')
  return {
    title: page ? `${name}, page ${page}` : name,
    description: `${name} from PolluxKart, a family business in India. Every price includes GST, and every order comes with a GST invoice.`,
    alternates: { canonical: addressOf(place, isFiltered ? undefined : filters) },
    robots: isFiltered ? { index: false, follow: true } : undefined,
  }
}

export default async function CategoryPage(props: Props) {
  const { slug, name, inside } = await categoryIn(props)
  const place = { category: slug }
  const filters = chosenAt(place, await props.searchParams)
  // Anybody can write endless filters into an address. Kept, they would push out what everybody needs.
  const isKept = filters.size === 0
  let list
  try {
    ;({ list } = await findProducts(
      isKept ? catalogApi(`category:${slug}`) : serverApi,
      place,
      filters,
    ))
  } catch (error) {
    // Search engines must see that a page of theirs failed.
    if (isKept && !(error instanceof ApiError && error.status === 404)) throw error
    return <PageFailed error={error} page={addressOf(place, filters)} />
  }

  return (
    <main className="mx-auto max-w-5xl space-y-6 px-4 py-8">
      <h1 className="text-2xl font-bold break-words">{name}</h1>
      {inside.length > 0 && (
        <nav aria-label={`Inside ${name}`}>
          <CategoryButtons categories={inside} />
        </nav>
      )}
      <ProductList place={place} filters={filters} list={list} />
    </main>
  )
}
