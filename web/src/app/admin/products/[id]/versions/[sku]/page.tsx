import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../../AdminFrame'
import { PageTitle } from '../../../../PageTitle'
import { DeleteSku } from '../../../ProductActions'
import { readProduct } from '../../../read'
import { SkuForm } from '../../../SkuForm'
import { versionsOf } from '../../../steps'

export const metadata: Metadata = {
  title: 'Change a version',
  description: `Change a version of a product of ${SHOP_NAME}, for the people who run it.`,
}

export default async function SkuPage({
  params,
}: PageProps<'/admin/products/[id]/versions/[sku]'>) {
  const { id, sku: skuId } = await params
  let found
  try {
    found = await readProduct(id)
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/versions/${skuId}`} />
  }
  const { product, choices } = found
  const sku = product.skus.find((one) => one.id === skuId)
  if (!sku) notFound()

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[
          { href: '/admin/products', text: 'Products' },
          { href: versionsOf(product), text: product.name },
        ]}
        title={`Change ${sku.code}`}
        line={
          product.status === 'PUBLISHED'
            ? 'Shoppers see a new price at once. You are asked first.'
            : 'Shoppers do not see it yet.'
        }
      />
      <SkuForm product={product} sku={sku} fields={choices} />
      {!product.wasShown && <DeleteSku product={product} sku={sku} />}
    </AdminFrame>
  )
}
