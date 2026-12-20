import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { listPage, metadataOfList } from '@/components/product/listPage'
import { CategoryButtons } from '@/components/store/CategoryButtons'
import { shownCategories } from '@/lib/shown-categories'

type Props = PageProps<'/c/[slug]'>

/** The categories are kept, so an address that somebody made up costs the API nothing. */
async function categoryIn({ params, searchParams: address }: Props) {
  const { slug } = await params
  const all = await shownCategories()
  const { name, inside } =
    all
      .flatMap((top) => [top, ...top.inside.map((inner) => ({ ...inner, inside: [] }))])
      .find((category) => category.slug === slug) ?? notFound()
  return { place: { category: slug }, name, address, inside }
}

export async function generateMetadata(props: Props): Promise<Metadata> {
  return metadataOfList(await categoryIn(props))
}

export default async function CategoryPage(props: Props) {
  const { inside, ...category } = await categoryIn(props)
  return listPage({
    ...category,
    above: inside.length > 0 && (
      <nav aria-label={`Inside ${category.name}`}>
        <CategoryButtons categories={inside} />
      </nav>
    ),
  })
}
