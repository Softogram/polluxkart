import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { asTree } from '@/lib/category'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { CategoryForm } from '../CategoryForm'
import { DeleteCategory } from '../DeleteCategory'
import { SpecFieldList } from '../SpecFieldList'

export const metadata: Metadata = {
  title: 'Change a category',
  description: `Change a category of ${SHOP_NAME}, for the people who run it.`,
}

export default async function CategoryPage({ params }: PageProps<'/admin/categories/[id]'>) {
  const { id } = await params
  let found, categories
  try {
    ;[found, { items: categories }] = await Promise.all([
      unwrap(serverApi.GET('/api/v1/admin/catalog/categories/{id}', { params: { path: { id } } })),
      unwrap(serverApi.GET('/api/v1/admin/catalog/categories')),
    ])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/categories/${id}`} />
  }
  const { category, fields } = found

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{category.name}</h1>
      <CategoryForm
        category={category}
        parents={asTree(categories)
          .map(({ top }) => top)
          .filter((top) => top.id !== id)}
      />
      <SpecFieldList category={id} fields={fields} />
      <DeleteCategory category={category} />
      <p className="text-sm">
        <TextLink href="/admin/categories">Back to the categories</TextLink>
      </p>
    </AdminFrame>
  )
}
