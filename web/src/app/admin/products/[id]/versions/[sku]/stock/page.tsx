import type { Metadata, Route } from 'next'
import { notFound } from 'next/navigation'
import type { ReactNode } from 'react'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { choicesOf } from '@/lib/product'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../../../../AdminFrame'
import { readHistory, readProduct, readStock } from '../../../../read'
import { AdjustForm, ReceiveForm } from '../../../../StockForms'
import { StockHistory } from '../../../../StockHistory'

export const metadata: Metadata = {
  title: 'Stock of a version',
  description: `How many of a version ${SHOP_NAME} has, and why, for the people who run it.`,
}

/** The numbers of one version, the two ways to change them, and every change so far. */
export default async function StockPage({
  params,
  searchParams,
}: PageProps<'/admin/products/[id]/versions/[sku]/stock'>) {
  const [{ id, sku: skuId }, { older }] = await Promise.all([params, searchParams])
  const cursor = typeof older === 'string' ? older : undefined
  const page = `/admin/products/${id}/versions/${skuId}/stock` as Route
  let found
  try {
    found = await readProduct(id)
  } catch (error) {
    return <PageFailed error={error} page={page} />
  }
  const { product, choices } = found
  const sku = product.skus.find((one) => one.id === skuId)
  // Also for a version of another product.
  if (!sku) notFound()
  let numbers, history
  try {
    ;[[numbers], history] = await Promise.all([readStock([skuId]), readHistory(skuId, cursor)])
  } catch (error) {
    return <PageFailed error={error} page={page} />
  }
  if (!numbers) throw new Error(`no numbers for ${skuId}`)
  const version = choicesOf(sku, choices)
  const what = `${product.name} (${version ? `${version}, ` : ''}code ${sku.code})`

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold break-words">{`Stock of ${what}`}</h1>
      <dl className="grid grid-cols-3 gap-4 text-sm">
        <Count name="In the shop">{numbers.onHand}</Count>
        <Count name="Held for orders">{numbers.reserved}</Count>
        <Count name="Can be sold">{numbers.available}</Count>
      </dl>

      <Part title="Receive">
        <p className="text-sm text-muted-foreground">When new units arrive.</p>
        <ReceiveForm sku={skuId} />
      </Part>

      <Part title="Adjust">
        <p className="text-sm text-muted-foreground">
          When units are damaged or lost, or when you counted them and the number is wrong.
        </p>
        <AdjustForm sku={skuId} what={what} onHand={numbers.onHand} />
      </Part>

      <Part title={cursor ? 'Older changes' : 'History'}>
        <StockHistory lines={history.items} names={history.names} />
        <nav aria-label="Pages of the history" className="flex flex-wrap gap-x-6 text-sm">
          {cursor && (
            <TextLink href={page} standsAlone>
              Newest changes
            </TextLink>
          )}
          {history.nextCursor && (
            <TextLink href={`${page}?older=${history.nextCursor}` as Route} standsAlone>
              Older changes
            </TextLink>
          )}
        </nav>
      </Part>

      <p className="text-sm">
        <TextLink href={`/admin/products/${id}`}>Back to the product</TextLink>
      </p>
    </AdminFrame>
  )
}

function Count({ name, children }: { name: string; children: number }) {
  return (
    <div className="rounded-lg border border-border p-3">
      <dt className="text-muted-foreground">{name}</dt>
      <dd className="text-2xl font-semibold tabular-nums">{children}</dd>
    </div>
  )
}

function Part({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section aria-label={title} className="space-y-4 rounded-lg border border-border p-4">
      <h2 className="text-lg font-semibold">{title}</h2>
      {children}
    </section>
  )
}
