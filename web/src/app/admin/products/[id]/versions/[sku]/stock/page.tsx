import { Equal, Minus, type LucideIcon } from 'lucide-react'
import type { Metadata, Route } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { choicesOf } from '@/lib/product'
import { SHOP_NAME } from '@/lib/shop'
import type { StockNumbers } from '@/lib/stock'
import { AdminFrame } from '../../../../../AdminFrame'
import { Box, Thumb } from '../../../../../Look'
import { PageTitle } from '../../../../../PageTitle'
import { readHistory, readLimitIfAny, readProduct, readStock } from '../../../../read'
import { WhatHappened } from '../../../../StockForms'
import { StockHistory } from '../../../../StockHistory'
import { StockBadge } from '../../../../Versions'

export const metadata: Metadata = {
  title: 'Stock of a version',
  description: `How many of a version ${SHOP_NAME} has, and why, for the people who run it.`,
}

/**
 * The numbers of one version, in the shop less held for orders is what can be sold; what happened, with the form
 * that fits; and every change so far.
 */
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
  let numbers, history, limit
  try {
    ;[[numbers], history, limit] = await Promise.all([
      readStock([skuId]),
      readHistory(skuId, cursor),
      readLimitIfAny(),
    ])
  } catch (error) {
    return <PageFailed error={error} page={page} />
  }
  if (!numbers) throw new Error(`no numbers for ${skuId}`)
  const version = choicesOf(sku, choices)
  const what = `${product.name} (${version ? `${version}, ` : ''}code ${sku.code})`
  // The first picture that shows this version, else the first one, as the shop shows it.
  const picture =
    product.pictures.find(({ field, value }) => field && sku.options[field] === value) ??
    product.pictures[0]

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[
          { href: '/admin/products', text: 'Products' },
          { href: `/admin/products/${id}` as Route, text: product.name },
        ]}
        title={`Stock of ${product.name}${version ? `, ${version}` : ''}`}
        beside={<StockBadge available={numbers.available} limit={limit} />}
        line={`Code ${sku.code}`}
        picture={
          <div className="hidden lg:block">
            <Thumb picture={picture} size="page" />
          </div>
        }
      />
      <Box label="The numbers">
        <Numbers numbers={numbers} />
      </Box>

      <WhatHappened sku={skuId} what={what} onHand={numbers.onHand} />

      <Box title={cursor ? 'Older changes' : 'What happened before'}>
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
      </Box>
    </AdminFrame>
  )
}

/**
 * "In the shop" less "held for orders" is "can be sold", in large numbers. The signs stand between the numbers for
 * the eye; a definition list holds only its names and numbers, so they stand inside the numbers, hidden. On a phone
 * the three stand one under the other, as a sum on paper, with the signs in a gutter at the left: in one row that
 * wraps, a sign would hang out of the box at the start of the second row.
 */
function Numbers({ numbers }: { numbers: StockNumbers }) {
  return (
    <dl className="flex flex-col gap-y-4 pl-9 lg:flex-row lg:items-start lg:gap-x-16 lg:pl-0">
      <Count name="In the shop">{numbers.onHand}</Count>
      <Count name="Held for orders" sign={Minus}>
        {numbers.reserved}
      </Count>
      <Count name="Can be sold" sign={Equal}>
        {numbers.available}
      </Count>
    </dl>
  )
}

function Count({
  name,
  sign: Sign,
  children,
}: {
  name: string
  sign?: LucideIcon
  children: number
}) {
  return (
    <div className="min-w-0 space-y-1">
      <dt className="text-sm text-muted-foreground">{name}</dt>
      <dd className="relative font-heading text-2xl font-bold tabular-nums lg:text-4xl">
        {Sign && (
          <Sign
            aria-hidden
            className="absolute top-1/2 -left-9 size-5 -translate-y-1/2 text-muted-foreground lg:-left-11 lg:size-6"
          />
        )}
        {children}
      </dd>
    </div>
  )
}
