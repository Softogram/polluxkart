import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { asTree } from '@/lib/category'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box } from '../../Look'
import { PageTitle } from '../../PageTitle'
import { CategoryForm } from '../CategoryForm'
import { CategoryLookForm } from '../CategoryLookForm'
import { DeleteCategory } from '../DeleteCategory'
import { onSaleIn, shownIfAny } from '../read'
import { SpecFieldList } from '../SpecFieldList'

export const metadata: Metadata = {
  title: 'Change a category',
  description: `Change a category of ${SHOP_NAME}, for the people who run it.`,
}

/** One category: first what is known about its products, then its face on the front page, its name and its tax. */
export default async function CategoryPage({ params }: PageProps<'/admin/categories/[id]'>) {
  const { id } = await params
  let found, categories, shown
  try {
    ;[found, { items: categories }, shown] = await Promise.all([
      unwrap(serverApi.GET('/api/v1/admin/catalog/categories/{id}', { params: { path: { id } } })),
      unwrap(serverApi.GET('/api/v1/admin/catalog/categories')),
      shownIfAny(),
    ])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/categories/${id}`} />
  }
  const { category, fields, look } = found
  const parent = categories.find(({ id: one }) => one === category.parent)
  const inside = categories.filter(({ parent: one }) => one === id).length
  const where = parent
    ? `Inside ${parent.name}.`
    : inside === 0
      ? 'At the top, with nothing inside.'
      : `At the top, with ${inside === 1 ? 'one category' : `${inside} categories`} inside.`
  const onSale = onSaleIn(category, shown)

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/categories', text: 'Categories' }]}
        title={category.name}
        line={`${onSale === 'Not known' ? 'Products on sale not known just now' : `${onSale} ${onSale === '1' ? 'product' : 'products'} on sale`}. ${where}`}
      />
      <SpecFieldList category={id} fields={fields} />
      <div className="grid items-start gap-6 lg:grid-cols-2">
        <Box title="On the front page">
          {category.parent === null ? (
            <>
              <p className="text-sm">
                The tile of the category shows its picture, or its icon until it has one.
              </p>
              <CategoryLookForm category={category} look={look} />
            </>
          ) : (
            <p className="text-sm">
              {`Only a category at the top has a picture and an icon. This one stands in the tile of ${parent?.name ?? 'its category'}.`}
            </p>
          )}
        </Box>
        <Box title="Name and tax">
          <CategoryForm
            category={category}
            parents={asTree(categories)
              .map(({ top }) => top)
              .filter((top) => top.id !== id)}
          />
        </Box>
      </div>
      <Box title="If it must go">
        <p className="text-sm">Only when no product and no other category stands in it.</p>
        <DeleteCategory category={category} />
      </Box>
    </AdminFrame>
  )
}
