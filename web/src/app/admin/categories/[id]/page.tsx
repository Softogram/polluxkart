import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { asTree } from '@/lib/category'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { CategoryForm } from '../CategoryForm'
import { CategoryLookForm } from '../CategoryLookForm'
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
  const { category, fields, look } = found

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{category.name}</h1>
      <CategoryForm
        category={category}
        parents={asTree(categories)
          .map(({ top }) => top)
          .filter((top) => top.id !== id)}
      />
      <section aria-labelledby="look" className="space-y-4">
        <h2 id="look" className="text-xl font-semibold">
          On the front page
        </h2>
        {category.parent === null ? (
          <>
            <p className="text-sm">
              The tile of the category shows its picture, or its icon until it has one.
            </p>
            <CategoryLookForm category={category} look={look} />
          </>
        ) : (
          <p className="text-sm">Only a category at the top has a picture and an icon.</p>
        )}
      </section>
      <SpecFieldList category={id} fields={fields} />
      <DeleteCategory category={category} />
      <p className="text-sm">
        <TextLink href="/admin/categories">Back to the categories</TextLink>
      </p>
    </AdminFrame>
  )
}
