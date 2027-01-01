import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { COUNTRIES } from '@/lib/country'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { ProductForm } from '../../ProductForm'
import { readCategoriesAndBrands, readProduct } from '../../read'
import { StepTitle } from '../../StepTitle'

export const metadata: Metadata = {
  title: 'Change a product',
  description: `Change a product of ${SHOP_NAME}, for the people who run it.`,
}

/** What a product is: the first step of a draft, or a page of its own once it was on sale. */
export default async function EditProductPage({ params }: PageProps<'/admin/products/[id]/edit'>) {
  const { id } = await params
  let found, choices
  try {
    ;[found, choices] = await Promise.all([readProduct(id), readCategoriesAndBrands()])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/edit`} />
  }
  const { product } = found

  return (
    <AdminFrame>
      <StepTitle
        found={found}
        step={0}
        title={`Change ${product.name}`}
        line="Five short steps. You can stop after each one and go on another day."
      />
      <ProductForm
        product={product}
        {...choices}
        countries={COUNTRIES}
        step={product.status === 'DRAFT' ? 0 : undefined}
      />
    </AdminFrame>
  )
}
