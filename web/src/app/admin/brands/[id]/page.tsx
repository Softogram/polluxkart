import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box } from '../../Look'
import { PageTitle } from '../../PageTitle'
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
      <PageTitle
        crumbs={[{ href: '/admin/brands', text: 'Brands' }]}
        title={brand.name}
        line={`Its web address is /brands/${brand.slug}, and stays when you rename it.`}
      />
      <Box title="Rename it">
        <BrandForm brand={brand} />
      </Box>
      <Box title="If it must go">
        <p className="text-sm">Only when no product has it.</p>
        <DeleteBrand brand={brand} />
      </Box>
    </AdminFrame>
  )
}
