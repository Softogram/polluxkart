import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { listPage, metadataOfList } from '@/components/product/listPage'
import { shownBrands } from '@/lib/shown-brands'

type Props = PageProps<'/brands/[slug]'>

/** The brands are kept, so an address that somebody made up costs the API nothing. */
async function brandIn({ params, searchParams: address }: Props) {
  const { slug } = await params
  const { name } = (await shownBrands()).find((brand) => brand.slug === slug) ?? notFound()
  return { place: { brand: slug }, name, address }
}

export async function generateMetadata(props: Props): Promise<Metadata> {
  return metadataOfList(await brandIn(props))
}

export default async function BrandPage(props: Props) {
  return listPage(await brandIn(props))
}
