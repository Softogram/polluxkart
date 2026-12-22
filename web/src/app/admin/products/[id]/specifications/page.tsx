import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { readProduct } from '../../read'
import { SpecForm } from '../../SpecForm'

export const metadata: Metadata = {
  title: 'Specifications of a product',
  description: `What is known about a product of ${SHOP_NAME}, for the people who run it.`,
}

export default async function SpecificationsPage({
  params,
}: PageProps<'/admin/products/[id]/specifications'>) {
  const { id } = await params
  let found
  try {
    found = await readProduct(id)
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/specifications`} />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">
        {`Specifications of ${found.product.name}`}
      </h1>
      <p className="text-sm text-muted-foreground">
        Leave empty what you do not know. Shoppers see only the others.
      </p>
      <SpecForm product={found.product} fields={found.facts} />
      <p className="text-sm">
        <TextLink href={`/admin/products/${id}`}>Back to the product</TextLink>
      </p>
    </AdminFrame>
  )
}
