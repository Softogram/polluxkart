import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { Box } from '../../../Look'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { readProduct } from '../../read'
import { SpecForm } from '../../SpecForm'
import { StepTitle } from '../../StepTitle'
import { stepAddress } from '../../steps'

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

  const { product, facts } = found
  return (
    <AdminFrame>
      <StepTitle
        found={found}
        step={3}
        title={`Specifications of ${product.name}`}
        line="What a shopper reads and compares. Leave empty what you do not know, and shoppers do not see it."
      />
      {facts.length === 0 ? (
        <Box label="No specifications">
          <p className="text-sm">
            {'Its category asks for none yet. '}
            <TextLink href={`/admin/categories/${product.category}`}>Add them there</TextLink>
            {product.status === 'DRAFT' && (
              <>
                {', or '}
                <TextLink href={stepAddress(product.id, 4)}>go on to the last step</TextLink>
              </>
            )}
            .
          </p>
        </Box>
      ) : (
        <SpecForm
          product={product}
          fields={facts}
          step={product.status === 'DRAFT' ? 3 : undefined}
        />
      )}
    </AdminFrame>
  )
}
