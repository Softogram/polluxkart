import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { COUNTRIES } from '@/lib/country'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'
import { ProductForm } from '../ProductForm'
import { readCategoriesAndBrands } from '../read'
import { Stepper } from '../Stepper'

export const metadata: Metadata = {
  title: 'Add a product',
  description: `Add a product to ${SHOP_NAME}, for the people who run it.`,
}

/** The first of five steps. It makes a draft, which only admins see. */
export default async function NewProductPage() {
  let choices
  try {
    choices = await readCategoriesAndBrands()
  } catch (error) {
    return <PageFailed error={error} page="/admin/products/new" />
  }

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/products', text: 'Products' }]}
        title="Add a product"
        line="Five short steps. You can stop after each one and go on another day."
      />
      <Stepper product={null} facts={[]} now={0} />
      <ProductForm {...choices} countries={COUNTRIES} step={0} />
    </AdminFrame>
  )
}
