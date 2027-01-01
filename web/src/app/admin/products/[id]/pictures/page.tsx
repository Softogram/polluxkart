import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { PictureForm } from '../../PictureForm'
import { readProduct } from '../../read'
import { StepTitle } from '../../StepTitle'

export const metadata: Metadata = {
  title: 'Pictures of a product',
  description: `What shoppers see of a product of ${SHOP_NAME}, for the people who run it.`,
}

export default async function PicturesPage({ params }: PageProps<'/admin/products/[id]/pictures'>) {
  const { id } = await params
  let found
  try {
    found = await readProduct(id)
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/pictures`} />
  }

  const { product } = found
  return (
    <AdminFrame>
      <StepTitle
        found={found}
        step={2}
        title={`Pictures of ${product.name}`}
        line="The first one stands in lists. Each needs a few words, for people who cannot see it. Nothing counts before you save."
      />
      <PictureForm
        product={product}
        choices={found.choices}
        step={product.status === 'DRAFT' ? 2 : undefined}
      />
    </AdminFrame>
  )
}
