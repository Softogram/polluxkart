import { Tags } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { asTree, type Category } from '@/lib/category'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'

export const metadata: Metadata = {
  title: 'Categories',
  description: `The categories of ${SHOP_NAME}, for the people who run it.`,
}

export default async function CategoriesPage() {
  let categories
  try {
    categories = (await unwrap(serverApi.GET('/api/v1/admin/catalog/categories'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/categories" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Categories</h1>
      {categories.length === 0 ? (
        <Empty
          icon={Tags}
          title="No category yet"
          next={{ href: '/admin/categories/new', text: 'Add a category' }}
        >
          Every product stands in a category, so begin here. Phones could be the first one.
        </Empty>
      ) : (
        <>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {asTree(categories).map(({ top, inside }) => (
              <li key={top.id} className="p-4">
                <Entry category={top} />
                {inside.length > 0 && (
                  <ul className="pl-6">
                    {inside.map((category) => (
                      <li key={category.id}>
                        <Entry category={category} />
                      </li>
                    ))}
                  </ul>
                )}
              </li>
            ))}
          </ul>
          <Link href="/admin/categories/new" className={buttonStyle()}>
            Add a category
          </Link>
        </>
      )}
    </AdminFrame>
  )
}

function Entry({ category: { id, name } }: { category: Category }) {
  return (
    <p className="py-2 break-words">
      <TextLink href={`/admin/categories/${id}`}>{name}</TextLink>
    </p>
  )
}
