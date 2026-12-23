import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { COUNTRIES } from '@/lib/country'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { ProductForm } from '../ProductForm'
import { readCategoriesAndBrands } from '../read'

export const metadata: Metadata = {
  title: 'Add a product',
  description: `Add a product to ${SHOP_NAME}, for the people who run it.`,
}

export default async function NewProductPage() {
  let choices
  try {
    choices = await readCategoriesAndBrands()
  } catch (error) {
    return <PageFailed error={error} page="/admin/products/new" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Add a product</h1>
      <p className="text-sm text-muted-foreground">
        Shoppers do not see it yet. Afterwards you add its versions with their prices.
      </p>
      <ProductForm {...choices} countries={COUNTRIES} />
      <p className="text-sm">
        <TextLink href="/admin/products">Back to the products</TextLink>
      </p>
    </AdminFrame>
  )
}
