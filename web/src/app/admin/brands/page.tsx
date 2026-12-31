import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { Box } from '../Look'
import { PageTitle } from '../PageTitle'
import { BrandForm } from './BrandForm'
import { BrandList } from './BrandList'

export const metadata: Metadata = {
  title: 'Brands',
  description: `The brands of ${SHOP_NAME}, for the people who run it.`,
}

/** A box to add a brand, then every brand with its web address, to rename or delete it. */
export default async function BrandsPage() {
  let brands
  try {
    brands = (await unwrap(serverApi.GET('/api/v1/admin/catalog/brands'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/brands" />
  }

  return (
    <AdminFrame>
      <PageTitle
        title="Brands"
        line="Every product has one. Shoppers filter by it, and each has a page of its own."
      />
      <Box title="Add a brand">
        <BrandForm />
      </Box>
      <BrandList brands={brands} />
    </AdminFrame>
  )
}
