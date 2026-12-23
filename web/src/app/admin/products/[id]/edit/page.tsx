import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { COUNTRIES } from '@/lib/country'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { ProductForm } from '../../ProductForm'
import { readCategoriesAndBrands, readProduct } from '../../read'

export const metadata: Metadata = {
  title: 'Change a product',
  description: `Change a product of ${SHOP_NAME}, for the people who run it.`,
}

export default async function EditProductPage({ params }: PageProps<'/admin/products/[id]/edit'>) {
  const { id } = await params
  let product, choices
  try {
    ;[{ product }, choices] = await Promise.all([readProduct(id), readCategoriesAndBrands()])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/edit`} />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{`Change ${product.name}`}</h1>
      <ProductForm product={product} {...choices} countries={COUNTRIES} />
      <p className="text-sm">
        <TextLink href={`/admin/products/${id}`}>Back to the product</TextLink>
      </p>
    </AdminFrame>
  )
}
