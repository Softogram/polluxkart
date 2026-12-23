import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../../AdminFrame'
import { readProduct } from '../../../read'
import { SkuForm } from '../../../SkuForm'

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

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{`Add a version of ${found.product.name}`}</h1>
      <SkuForm product={found.product} fields={found.choices} />
      <p className="text-sm">
        <TextLink href={`/admin/products/${id}`}>Back to the product</TextLink>
      </p>
    </AdminFrame>
  )
}
