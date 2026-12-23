import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { BrandForm } from '../BrandForm'

export const metadata: Metadata = {
  title: 'Add a brand',
  description: `Add a brand to ${SHOP_NAME}, for the people who run it.`,
}

export default async function NewBrandPage() {
  try {
    // The form needs nothing, but nobody except an admin may see it.
    await unwrap(serverApi.GET('/api/v1/admin/catalog/brands'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/brands/new" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Add a brand</h1>
      <BrandForm />
      <p className="text-sm">
        <TextLink href="/admin/brands">Back to the brands</TextLink>
      </p>
    </AdminFrame>
  )
}
