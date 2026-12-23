import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { BrandForm, DeleteBrand } from '../BrandForm'

export const metadata: Metadata = {
  title: 'Change a brand',
  description: `Rename or delete a brand of ${SHOP_NAME}, for the people who run it.`,
}

export default async function BrandPage({ params }: PageProps<'/admin/brands/[id]'>) {
  const { id } = await params
  let brands
  try {
    brands = (await unwrap(serverApi.GET('/api/v1/admin/catalog/brands'))).items
  } catch (error) {
    return <PageFailed error={error} page={`/admin/brands/${id}`} />
  }
  const brand = brands.find((known) => known.id === id)
  if (!brand) notFound()

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{brand.name}</h1>
      <BrandForm brand={brand} />
      <DeleteBrand brand={brand} />
      <p className="text-sm">
        <TextLink href="/admin/brands">Back to the brands</TextLink>
      </p>
    </AdminFrame>
  )
}
