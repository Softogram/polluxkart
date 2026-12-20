import { ChevronRight, ReceiptText, ShieldCheck } from 'lucide-react'
import type { Metadata } from 'next'
import type { ReactNode } from 'react'
import { Description } from '@/components/product/Description'
import { Facts } from '@/components/product/Facts'
import { Gallery } from '@/components/product/Gallery'
import { Specifications } from '@/components/product/Specifications'
import { VersionChoices } from '@/components/product/VersionChoices'
import { CategoryLink } from '@/components/store/CategoryLink'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { pageOf } from '@/lib/api/product-list'
import { countryName } from '@/lib/country'
import { formatPaise } from '@/lib/format'
import { choiceInWords, inMonths, inPieces } from '@/lib/product'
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

/** Every version has the address of the product for search engines, because it is the same page. */
export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug } = await params
  const product = await shownProduct(slug)
  return {
    title: fullName(product),
    description: inShort(product),
    alternates: { canonical: pageOfProduct(slug) },
  }
}

/** As many facts as fit below a title in a search engine. No price, because others keep this text for weeks. */
function inShort(product: ShownProduct): string {
  const { specifications, warrantyMonths, countryOfOrigin } = product
  const facts = [
    ...specifications.flatMap(({ label, value, ...kind }) =>
      value == null ? [] : [`${label}: ${choiceInWords(kind, value)}.`],
    ),
    ...(warrantyMonths ? [`${inMonths(warrantyMonths)} warranty.`] : []),
    `Country of origin: ${countryName(countryOfOrigin)}.`,
  ]
  const [from, most] = [' from PolluxKart, a family business in India.', 160]
  const start = shortened(fullName(product), most - from.length) + from
  return facts.reduce((text, fact) => {
    const longer = `${text} ${fact}`
    return longer.length <= most ? longer : text
  }, start)
}

const shortened = (text: string, most: number) =>
  text.length <= most ? text : `${text.slice(0, most - 1).trimEnd()}…`

export default async function ProductPage({ params, searchParams }: Props) {
  const product = await shownProduct((await params).slug)
  const version = versionFor(product, [(await searchParams).spec ?? []].flat())
  const { pictures, areOfOthers } = picturesOf(product, version)
  const { name, brand, description, specifications } = product

  return (
    <main className="mx-auto max-w-5xl space-y-10 px-4 py-4">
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
            <div>
              <TextLink href={pageOf({ brand: brand.slug })} prefetch={false} standsAlone>
                {brand.name}
              </TextLink>
              <h1 className="text-2xl font-bold break-words sm:text-3xl">{name}</h1>
            </div>
            <Price version={version} />
            <VersionChoices product={product} version={version} />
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
