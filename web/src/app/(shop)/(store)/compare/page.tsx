import { Columns3 } from 'lucide-react'
import type { Metadata } from 'next'
import { ComparisonTable } from '@/components/product/ComparisonTable'
import { KeepChoice } from '@/components/product/KeepChoice'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { TextLink } from '@/components/ui/TextLink'
import { isTag } from '@/lib/api/catalog'
import { ApiError, unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { pageOf } from '@/lib/api/product-list'
import type { components } from '@/lib/api/schema'
import { serverApi } from '@/lib/api/server'
import { comparisonOf, MOST, productsIn } from '@/lib/compare'
import { SHOP_NAME } from '@/lib/shop'

type Comparison = components['schemas']['ComparisonView']

export const metadata: Metadata = {
  title: 'Compare products',
  description: `Up to four products from ${SHOP_NAME} side by side, with their prices and specifications. What differs is marked.`,
}

const TO_THE_SHOP = { href: '/', text: 'Look around the shop' } as const

/** There is no end to such addresses, so the answer is not kept, as with the filters of a list. */
async function compare(products: string[]): Promise<Comparison> {
  // What no product can have as its address is as good as gone.
  const product = products.filter((slug) => isTag(`product:${slug}`))
  return product.length === 0
    ? { products: [], specifications: [] }
    : unwrap(serverApi.GET('/api/v1/compare', { params: { query: { product } } }))
}

export default async function ComparePage({ searchParams }: PageProps<'/compare'>) {
  const asked = productsIn(await searchParams)
  if (asked.length === 0) {
    return (
      <main>
        <Empty icon={Columns3} title="Nothing to compare yet" next={TO_THE_SHOP} isPage>
          Tick “Compare” on two to four products of one category. A bar at the bottom of the screen
          then leads here.
        </Empty>
      </main>
    )
  }

  const wanted = asked.slice(0, MOST)
  let comparison
  try {
    comparison = await compare(wanted)
  } catch (error) {
    if (error instanceof ApiError && error.code === 'products_not_comparable') {
      return (
        <main>
          <Empty
            icon={Columns3}
            title="These products cannot be compared"
            next={TO_THE_SHOP}
            isPage
          >
            {explain(error)}
          </Empty>
        </main>
      )
    }
    return <PageFailed error={error} page={comparisonOf(asked)} />
  }

  const { products } = comparison
  const category = products[0]?.category ?? null
  const gone = wanted.length - products.length
  const keep = <KeepChoice category={category} products={products.map(({ slug }) => slug)} />
  if (products.length < 2) {
    return (
      <main>
        {keep}
        <Empty
          icon={Columns3}
          title={category ? 'One more is needed' : 'Not on sale any more'}
          next={
            category
              ? { href: pageOf({ category: category.slug }), text: `Show ${category.name}` }
              : TO_THE_SHOP
          }
          isPage
        >
          {category && gone > 0 && `${goneInWords(gone)} `}
          {category
            ? `Tick “Compare” on another product next to ${products[0]!.name}.`
            : 'Nothing that this address asks for is on sale now.'}
        </Empty>
      </main>
    )
  }

  return (
    <main className={`${PAGE_WIDTH} space-y-6 py-8`}>
      {keep}
      <div className="space-y-2">
        <h1 className="text-2xl font-bold">Compare products</h1>
        {asked.length > MOST && (
          <p>{`No more than ${MOST} products fit side by side, so these are the first ones.`}</p>
        )}
        {gone > 0 && <p>{goneInWords(gone)}</p>}
        <p className="text-sm text-muted-foreground">Prices include all taxes.</p>
      </div>
      <ComparisonTable {...comparison} />
      {comparison.specifications.length === 0 && (
        <p>We have no specifications to compare them by yet. Their own pages say what we know.</p>
      )}
      {products.length < MOST && (
        <p>
          <TextLink href={pageOf({ category: category!.slug })} prefetch={false} standsAlone>
            {`Add another one from ${category!.name}`}
          </TextLink>
        </p>
      )}
    </main>
  )
}

const goneInWords = (many: number) =>
  many === 1
    ? 'One product of this address is not on sale any more, so it is left out.'
    : `${many} products of this address are not on sale any more, so they are left out.`
