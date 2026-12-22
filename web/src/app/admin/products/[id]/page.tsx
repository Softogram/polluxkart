import type { Metadata } from 'next'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { Description } from '@/components/product/Description'
import { Facts } from '@/components/product/Facts'
import { ProductPicture } from '@/components/product/ProductPicture'
import { PageFailed } from '@/components/states/PageFailed'
import { Badge } from '@/components/ui/Badge'
import { buttonStyle } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { percentOf, type SpecField } from '@/lib/category'
import { countryName } from '@/lib/country'
import { formatPaise } from '@/lib/format'
import {
  choicesOf,
  inMonths,
  inPieces,
  NEEDS,
  STATUS,
  textOf,
  type Product,
  type Sku,
} from '@/lib/product'
import { SHOP_NAME } from '@/lib/shop'
import type { StockNumbers } from '@/lib/stock'
import { AdminFrame } from '../../AdminFrame'
import { DeleteProduct, SaleButton } from '../ProductActions'
import { readCategoriesAndBrands, readProduct, readStock } from '../read'

export const metadata: Metadata = {
  title: 'A product',
  description: `A product of ${SHOP_NAME}, for the people who run it.`,
}

/** All about one product. Each part is changed on a page of its own. */
export default async function ProductPage({ params }: PageProps<'/admin/products/[id]'>) {
  const { id } = await params
  let found, brands, stock
  try {
    ;[found, { brands }] = await Promise.all([readProduct(id), readCategoriesAndBrands()])
    stock = await readStock(found.product.skus.map((sku) => sku.id))
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}`} />
  }
  const { product, category, choices, facts } = found
  const { text, badge } = STATUS[product.status]

  return (
    <AdminFrame>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-2xl font-bold break-words">{product.name}</h1>
        <Badge kind={badge}>{text}</Badge>
      </div>
      {product.missing.length > 0 && <Missing missing={product.missing} />}
      <SaleButton product={product} />

      <Part title="Versions">
        <Versions product={product} choices={choices} stock={stock} />
        <Link
          href={`/admin/products/${id}/versions/new`}
          className={buttonStyle({ kind: 'outline' })}
        >
          Add a version
        </Link>
      </Part>

      <Part title="Pictures">
        <Pictures product={product} />
        <p className="text-sm">
          <TextLink href={`/admin/products/${id}/pictures`}>Change the pictures</TextLink>
        </p>
      </Part>

      <Part title="The product">
        <Facts
          facts={[
            ['Brand', brands.find((brand) => brand.id === product.brand)?.name],
            ['Category', category.name],
            ['Model number', product.modelNumber],
            ['Warranty', product.warrantyMonths && inMonths(product.warrantyMonths)],
            ['In the box', inPieces(product.pieces)],
            ['HSN code', product.hsnCode],
            ['GST rate', product.gstRateBps != null && `${percentOf(product.gstRateBps)}%`],
            [
              'Country where it was made',
              product.countryOfOrigin && countryName(product.countryOfOrigin),
            ],
            ['Manufacturer or importer', product.maker],
            [
              'Web address',
              // For everybody else it is not there before that.
              product.status === 'PUBLISHED' ? (
                <TextLink key="page" href={`/p/${product.slug}`}>
                  {`/p/${product.slug}`}
                </TextLink>
              ) : (
                `/p/${product.slug}`
              ),
            ],
          ]}
        />
        {product.description && <Description text={product.description} />}
        <p className="text-sm">
          <TextLink href={`/admin/products/${id}/edit`}>Change the product</TextLink>
        </p>
      </Part>

      <Part title="Specifications">
        <Specifications product={product} facts={facts} />
      </Part>

      {!product.wasShown && <DeleteProduct product={product} />}
      <p className="text-sm">
        <TextLink href="/admin/products">Back to the products</TextLink>
      </p>
    </AdminFrame>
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

function Missing({ missing }: { missing: Product['missing'] }) {
  return (
    <div className="space-y-2 text-sm">
      <p>Before shoppers can see it, it needs:</p>
      <ul className="list-disc pl-5">
        {missing.map((what) => (
          <li key={what}>{NEEDS[what]}</li>
        ))}
      </ul>
    </div>
  )
}

interface VersionsProps {
  product: Product
  choices: SpecField[]
  /** In the order of the versions. */
  stock: StockNumbers[]
}

function Versions({ product, choices, stock }: VersionsProps) {
  if (product.skus.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">
        None yet. A version is what a shopper buys, such as the black one, and it has the price.
      </p>
    )
  }
  return (
    <ul className="divide-y divide-border">
      {product.skus.map((sku, place) => (
        <li key={sku.id} className="space-y-1 py-3 text-sm break-words">
          <p>
            <TextLink href={`/admin/products/${product.id}/versions/${sku.id}`}>
              {choicesOf(sku, choices) || sku.code}
            </TextLink>
          </p>
          <p className="text-muted-foreground">{aboutSku(sku)}</p>
          <p>
            {inStock(stock[place]!)}{' '}
            <TextLink href={`/admin/products/${product.id}/versions/${sku.id}/stock`}>
              Stock and history
            </TextLink>
          </p>
        </li>
      ))}
    </ul>
  )
}

function aboutSku({ code, pricePaise, mrpPaise, active }: Sku): string {
  const price = `${formatPaise(pricePaise)}, MRP ${formatPaise(mrpPaise)}`
  return [code, price, !active && 'not sold'].filter(Boolean).join(' · ')
}

/** Such as "10 in the shop, 2 held for orders, 8 can be sold." */
function inStock({ onHand, reserved, available }: StockNumbers): string {
  if (onHand === 0) return 'None in the shop.'
  const held = reserved === 0 ? '' : `, ${reserved} held for orders`
  return `${onHand} in the shop${held}, ${available} can be sold.`
}

function Pictures({ product: { pictures } }: { product: Product }) {
  if (pictures.length === 0) {
    return <p className="text-sm text-muted-foreground">None yet. The first one stands in lists.</p>
  }
  return (
    <ul className="flex flex-wrap gap-4">
      {pictures.map(({ picture, files, alt, value }) => (
        <li key={picture} className="w-32 space-y-1 text-sm break-words">
          <ProductPicture files={files} alt={alt} sizes="8rem" />
          {value && <p className="text-muted-foreground">Only {value}</p>}
        </li>
      ))}
    </ul>
  )
}

function Specifications({ product, facts }: { product: Product; facts: SpecField[] }) {
  if (facts.length === 0) {
    return (
      <p className="text-sm">
        Its category has none yet.{' '}
        <TextLink href={`/admin/categories/${product.category}`}>Add them there</TextLink>
      </p>
    )
  }
  return (
    <>
      <Facts
        facts={product.specifications.map((value) => {
          const field = facts.find(({ id }) => id === value.field)
          return [field?.label ?? '', textOf(value, field?.unit ?? null)]
        })}
      />
      <p className="text-sm">
        <TextLink href={`/admin/products/${product.id}/specifications`}>
          Change the specifications
        </TextLink>
      </p>
    </>
  )
}
