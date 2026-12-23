import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { asTree } from '@/lib/category'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { CategoryForm } from '../CategoryForm'

export const metadata: Metadata = {
  title: 'Add a category',
  description: `Add a category to ${SHOP_NAME}, for the people who run it.`,
}

export default async function NewCategoryPage() {
  let categories
  try {
    categories = (await unwrap(serverApi.GET('/api/v1/admin/catalog/categories'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/categories/new" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Add a category</h1>
      <CategoryForm parents={asTree(categories).map(({ top }) => top)} />
      <p className="text-sm">
        <TextLink href="/admin/categories">Back to the categories</TextLink>
      </p>
    </AdminFrame>
  )
}
