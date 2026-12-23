import { Factory } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'

export const metadata: Metadata = {
  title: 'Brands',
  description: `The brands of ${SHOP_NAME}, for the people who run it.`,
}

export default async function BrandsPage() {
  let brands
  try {
    brands = (await unwrap(serverApi.GET('/api/v1/admin/catalog/brands'))).items
  } catch (error) {
    return <PageFailed error={error} page="/admin/brands" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Brands</h1>
      {brands.length === 0 ? (
        <Empty
          icon={Factory}
          title="No brand yet"
          next={{ href: '/admin/brands/new', text: 'Add a brand' }}
        >
          Every product has a brand. Add those that you sell.
        </Empty>
      ) : (
        <>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {brands.map(({ id, name }) => (
              <li key={id} className="px-4 py-3 break-words">
                <TextLink href={`/admin/brands/${id}`}>{name}</TextLink>
              </li>
            ))}
          </ul>
          <Link href="/admin/brands/new" className={buttonStyle()}>
            Add a brand
          </Link>
        </>
      )}
    </AdminFrame>
  )
}
