import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { PictureForm } from '../../PictureForm'
import { readProduct } from '../../read'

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

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{`Pictures of ${found.product.name}`}</h1>
      <p className="text-sm text-muted-foreground">
        The first one stands in lists. Each is shown whole and on white, whatever its shape.
      </p>
      <PictureForm product={found.product} choices={found.choices} />
      <p className="text-sm">
        <TextLink href={`/admin/products/${id}`}>Back to the product</TextLink>
      </p>
    </AdminFrame>
  )
}
