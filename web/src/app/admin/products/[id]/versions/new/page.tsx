import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../../AdminFrame'
import { PageTitle } from '../../../../PageTitle'
import { readProduct } from '../../../read'
import { SkuForm } from '../../../SkuForm'
import { versionsOf } from '../../../steps'

export const metadata: Metadata = {
  title: 'Add a version',
  description: `Add a version of a product of ${SHOP_NAME}, for the people who run it.`,
}

export default async function NewSkuPage({
  params,
}: PageProps<'/admin/products/[id]/versions/new'>) {
  const { id } = await params
  let found
  try {
    found = await readProduct(id)
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/versions/new`} />
  }

  const { product } = found
  return (
    <AdminFrame>
      <PageTitle
        crumbs={[
          { href: '/admin/products', text: 'Products' },
          { href: versionsOf(product), text: product.name },
        ]}
        title="Add a version"
        line="A version is what a shopper buys, such as the black one. It has the price."
      />
      <SkuForm product={product} fields={found.choices} />
    </AdminFrame>
  )
}
