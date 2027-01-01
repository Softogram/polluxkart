import { ArrowRight } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { buttonStyle } from '@/components/ui/Button'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../AdminFrame'
import { Box } from '../../../Look'
import { readLimitIfAny, readProduct, readStock } from '../../read'
import { SkuForm } from '../../SkuForm'
import { StepTitle } from '../../StepTitle'
import { DRAFTS, stepAddress, STEPS } from '../../steps'
import { Versions } from '../../Versions'

export const metadata: Metadata = {
  title: 'Versions and prices',
  description: `The versions of a product of ${SHOP_NAME} and their prices, for the people who run it.`,
}

/** Step 2 of a draft: its versions, and below them the form for the next one. */
export default async function VersionsPage({ params }: PageProps<'/admin/products/[id]/versions'>) {
  const { id } = await params
  let found, stock, limit
  try {
    found = await readProduct(id)
    ;[stock, limit] = await Promise.all([
      readStock(found.product.skus.map((sku) => sku.id)),
      readLimitIfAny(),
    ])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}/versions`} />
  }
  const { product, choices } = found

  return (
    <AdminFrame>
      <StepTitle
        found={found}
        step={1}
        title={`Versions of ${product.name}`}
        line="A version is what a shopper buys, such as the black one. Each has its own price and stock."
      />
      <Versions product={product} choices={choices} stock={stock} limit={limit} />
      <Box title={product.skus.length === 0 ? 'Add the first version' : 'Add the next version'}>
        <SkuForm product={product} fields={choices} inList />
      </Box>
      {product.status === 'DRAFT' && (
        <div className="flex flex-col gap-3 border-t border-border pt-5 lg:flex-row lg:items-center">
          <Link href={stepAddress(id, 2)} className={buttonStyle({ size: 'phoneWide' })}>
            {STEPS[1].onward}
            <ArrowRight aria-hidden />
          </Link>
          <Link href={DRAFTS} className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}>
            Stop here
          </Link>
          <p className="text-sm text-muted-foreground">
            Each version is saved when it is added. The product stays a draft. Only admins see it.
          </p>
        </div>
      )}
    </AdminFrame>
  )
}
