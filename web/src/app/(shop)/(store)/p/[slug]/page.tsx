import { ChevronRight, ReceiptText, ShieldCheck } from 'lucide-react'
import type { Metadata } from 'next'
import type { ReactNode } from 'react'
import { AddToCart } from '@/components/cart/AddToCart'
import { Availability } from '@/components/product/Availability'
import { CompareBox } from '@/components/product/CompareBox'
import { DeliveryCheck } from '@/components/product/DeliveryCheck'
import { Description } from '@/components/product/Description'
import { Facts } from '@/components/product/Facts'
import { Gallery } from '@/components/product/Gallery'
import { PriceBar } from '@/components/product/PriceBar'
import { Specifications } from '@/components/product/Specifications'
import { VersionChoices } from '@/components/product/VersionChoices'
import { Reviews } from '@/components/review/Reviews'
import { WishlistHeart } from '@/components/product/WishlistHeart'
import { CategoryLink } from '@/components/store/CategoryLink'
import { ForSearchEngines } from '@/components/store/ForSearchEngines'
import { Badge } from '@/components/ui/Badge'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { TextLink } from '@/components/ui/TextLink'
import { pageOf } from '@/lib/api/product-list'
import { isInStock, stockOf } from '@/lib/availability'
import { countryName } from '@/lib/country'
import { formatPaise } from '@/lib/format'
import { PREVIEW } from '@/lib/preview'
import { inMonths, inPieces } from '@/lib/product'
import { dataOf, inShort } from '@/lib/product-data'
import { reviewsOf } from '@/lib/reviews'
import {
  fullName,
  pageOfProduct,
  picturesOf,
  versionFor,
  type ShownProduct,
  type Version,
} from '@/lib/product-page'
import { shownProduct } from '@/lib/shown-product'

type Props = PageProps<'/p/[slug]'>

/**
 * Every version has the address of the product for search engines, because it is the same page. But somebody who
 * sends the blue one to a friend sends a picture of the blue one.
 */
export async function generateMetadata({ params, searchParams }: Props): Promise<Metadata> {
  const product = await shownProduct((await params).slug)
  const { preview, alt } = picturesOf(product, await chosenIn(product, searchParams)).pictures[0]!
  return {
    title: fullName(product),
    description: inShort(product),
    alternates: { canonical: pageOfProduct(product.slug) },
    openGraph: {
      ...PREVIEW,
      images: { url: preview.address, width: preview.width, height: preview.height, alt },
    },
  }
}

const chosenIn = async (product: ShownProduct, searchParams: Props['searchParams']) =>
  versionFor(product, [(await searchParams).spec ?? []].flat())

export default async function ProductPage({ params, searchParams }: Props) {
  const product = await shownProduct((await params).slug)
  const version = await chosenIn(product, searchParams)
  // The stock is asked anew for every visit, never kept: it changes with every sale. The reviews are kept.
  const [stock, reviews] = await Promise.all([stockOf(product), reviewsOf(product)])
  const inStock = isInStock(stock, version)
  const { pictures, areOfOthers } = picturesOf(product, version)
  const { name, brand, description, specifications } = product

  return (
    <main className={`${PAGE_WIDTH} space-y-10 py-4`}>
      <ForSearchEngines
        data={dataOf(product, version, process.env.SITE_PUBLIC_URL!, inStock, reviews?.summary)}
      />
      <div className="space-y-2">
        <Path categories={product.categories} />
        <div className="grid items-start gap-4 lg:grid-cols-2 lg:gap-8">
          <div className="min-w-0 space-y-2">
            <Gallery name={fullName(product)} pictures={pictures} />
            {areOfOthers && (
              <p className="text-sm text-muted-foreground">
                We have no picture of this version yet. These show another one.
              </p>
            )}
          </div>
          <div className="min-w-0 space-y-6">
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                <TextLink href={pageOf({ brand: brand.slug })} prefetch={false} standsAlone>
                  {brand.name}
                </TextLink>
                <h1 className="text-2xl font-bold break-words sm:text-3xl">{name}</h1>
              </div>
              {/* Outside the price block, which the bar at the bottom of a phone stands in for. */}
              <WishlistHeart product={product.id} name={name} />
            </div>
            {/* On a phone, a bar at the bottom of the screen stands in for it while it is out of sight. */}
            <PriceBar
              sku={version.id}
              pricePaise={version.pricePaise}
              mrpPaise={version.mrpPaise}
              inStock={inStock}
              name={fullName(product)}
            >
              <div className="space-y-3">
                <Price version={version} />
                <Availability inStock={inStock} />
              </div>
              {/* When nobody could check the stock, the button stands there, and the server decides. */}
              {inStock === false ? (
                <p className="text-sm">
                  This version cannot go into your cart while it is out of stock. Another one may be
                  in stock.
                </p>
              ) : (
                // Another version begins without the sentence of the one before.
                <AddToCart key={version.id} sku={version.id} priceSeenPaise={version.pricePaise} />
              )}
            </PriceBar>
            <DeliveryCheck />
            <VersionChoices product={product} version={version} stock={stock} />
            <CompareBox slug={product.slug} name={name} category={product.categories.at(-1)!} />
            <Promises product={product} />
          </div>
        </div>
      </div>
      {description && (
        <Part title="About this product">
          <Description text={description} />
        </Part>
      )}
      {specifications.some(({ value }) => value != null) && (
        <Part title="Specifications">
          <Specifications specifications={specifications} />
        </Part>
      )}
      <Part title="Product details">
        <Details product={product} />
      </Part>
      <Part title="Reviews">
        <Reviews product={product.id} page={reviews} />
      </Part>
    </main>
  )
}

/** Where the product stands in the shop, such as "Audio > Earbuds". */
function Path({ categories }: Pick<ShownProduct, 'categories'>) {
  return (
    <nav aria-label="Breadcrumb">
      <ol className="flex flex-wrap items-center gap-x-2 text-sm">
        {categories.map((category, place) => (
          <li key={category.slug} className="flex min-w-0 items-center gap-2">
            {place > 0 && <ChevronRight aria-hidden className="size-4 shrink-0" />}
            <CategoryLink
              category={category}
              className="inline-flex min-h-11 min-w-11 items-center break-words underline-offset-4 hover:underline"
            />
          </li>
        ))}
      </ol>
    </nav>
  )
}

/** Every number comes from the API. A screen reader says them when somebody chooses another version. */
function Price({ version: { pricePaise, mrpPaise, discountPercent } }: { version: Version }) {
  const mrp = formatPaise(mrpPaise)
  return (
    <div role="status" className="space-y-1">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <p className="font-heading text-3xl font-bold">{formatPaise(pricePaise)}</p>
        <p className="text-muted-foreground">MRP {pricePaise < mrpPaise ? <s>{mrp}</s> : mrp}</p>
        {discountPercent > 0 && <Badge kind="secondary">{discountPercent}% off</Badge>}
      </div>
      <p className="text-sm text-muted-foreground">Inclusive of all taxes</p>
    </div>
  )
}

/** Only what is true for this product. */
function Promises({ product: { warrantyMonths } }: { product: ShownProduct }) {
  return (
    <ul className="space-y-3 border-t border-border pt-6 text-sm">
      {warrantyMonths && (
        <li className="flex gap-3">
          <ShieldCheck aria-hidden className="size-5 shrink-0" />
          {inMonths(warrantyMonths)} warranty
        </li>
      )}
      <li className="flex gap-3">
        <ReceiptText aria-hidden className="size-5 shrink-0" />A GST invoice with every order
      </li>
    </ul>
  )
}

function Part({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section aria-label={title} className="space-y-3">
      <h2 className="text-xl font-semibold">{title}</h2>
      {children}
    </section>
  )
}

/** The law wants all of this before somebody buys, except for the model number. See docs/product/compliance.md. */
function Details({ product }: { product: ShownProduct }) {
  return (
    <Facts
      facts={[
        ['Kind of product', product.categories.at(-1)!.name],
        ['Model number', product.modelNumber],
        ['In the box', inPieces(product.pieces)],
        ['Country of origin', countryName(product.countryOfOrigin)],
        ['Manufacturer or importer', product.maker],
      ]}
    />
  )
}
