import { Check, ExternalLink, Plus } from 'lucide-react'
import type { Metadata, Route } from 'next'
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
import { inMonths, inPieces, NEEDS, STATUS, textOf, type Product } from '@/lib/product'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'
import { Box, Thumb } from '../../Look'
import { PageTitle } from '../../PageTitle'
import { DeleteProduct, SaleButton } from '../ProductActions'
import { readCategoriesAndBrands, readLimitIfAny, readProduct, readStock } from '../read'
import { StepTitle } from '../StepTitle'
import { firstMissing, isDone, knownOf, stepAddress, STEPS, type Step } from '../steps'
import { Versions } from '../Versions'

export const metadata: Metadata = {
  title: 'A product',
  description: `A product of ${SHOP_NAME}, for the people who run it.`,
}

type Found = Awaited<ReturnType<typeof readProduct>>

/**
 * One product. A draft's page is its last step, "Check and sell"; once a product was on sale, its versions come
 * first, then its pictures, specifications and description, with what is known about it beside them.
 */
export default async function ProductPage({ params }: PageProps<'/admin/products/[id]'>) {
  const { id } = await params
  let found, brands, stock, limit
  try {
    ;[found, { brands }] = await Promise.all([readProduct(id), readCategoriesAndBrands()])
    ;[stock, limit] = await Promise.all([
      readStock(found.product.skus.map((sku) => sku.id)),
      readLimitIfAny(),
    ])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products/${id}`} />
  }
  const brand = brands.find(({ id: one }) => one === found.product.brand)?.name ?? ''

  if (found.product.status === 'DRAFT') {
    return (
      <AdminFrame>
        <StepTitle
          found={found}
          step={4}
          title={found.product.name}
          line="Everything the shop needs to know, in one look."
        />
        <CheckAndSell found={found} brand={brand} />
      </AdminFrame>
    )
  }

  const { product, category, choices, facts } = found
  const { text, badge } = STATUS[product.status]
  return (
    <AdminFrame>
      <PageTitle
        crumbs={[{ href: '/admin/products', text: 'Products' }]}
        title={product.name}
        beside={<Badge kind={badge}>{text}</Badge>}
        line={[brand, category.name, versionsInWords(product)].join(' · ')}
        picture={
          <div className="hidden lg:block">
            <Thumb picture={product.pictures[0]} size="page" />
          </div>
        }
        aside={
          product.status === 'PUBLISHED' && (
            <Link
              href={`/p/${product.slug}` as Route}
              className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}
            >
              See it in the shop
              <ExternalLink aria-hidden />
            </Link>
          )
        }
      />
      {product.missing.length > 0 && <Missing product={product} />}

      <Box
        title="Versions"
        aside={
          <Link
            href={`/admin/products/${id}/versions/new`}
            className={buttonStyle({ kind: 'outline' })}
          >
            <Plus aria-hidden />
            Add a version
          </Link>
        }
      >
        <Versions product={product} choices={choices} stock={stock} limit={limit} />
      </Box>

      <div className="grid items-start gap-6 lg:grid-cols-3">
        <div className="space-y-6 lg:col-span-2">
          <Box
            title="Pictures"
            aside={<ChangeLink href={stepAddress(id, 2)} what="the pictures" />}
          >
            <Pictures product={product} />
          </Box>
          <Box
            title="Specifications"
            aside={
              facts.length > 0 && <ChangeLink href={stepAddress(id, 3)} what="the specifications" />
            }
          >
            <Specifications product={product} facts={facts} />
          </Box>
          <Box
            title="Description"
            aside={<ChangeLink href={stepAddress(id, 0)} what="the description" />}
          >
            {product.description ? (
              <Description text={product.description} />
            ) : (
              <p className="text-sm text-muted-foreground">None yet.</p>
            )}
          </Box>
        </div>
        <div className="space-y-6">
          <Box title="About it" aside={<ChangeLink href={stepAddress(id, 0)} what="what it is" />}>
            <Facts facts={factsOf(product, brand, category.name)} />
          </Box>
          <IfItMustGo product={product} />
        </div>
      </div>
    </AdminFrame>
  )
}

/** "Change", which a screen reader hears with what it changes. */
function ChangeLink({ href, what }: { href: Route; what: string }) {
  return (
    <TextLink href={href} standsAlone>
      Change <span className="sr-only">{what}</span>
    </TextLink>
  )
}

/** Such as "4 versions from ₹17,999", of the versions that are sold. The lowest is chosen, nothing is worked out. */
function versionsInWords({ skus }: Product): string {
  const sold = skus.filter(({ active }) => active).map(({ pricePaise }) => pricePaise)
  if (sold.length === 0) return 'No version is sold'
  const lowest = formatPaise(Math.min(...sold))
  return sold.length === 1 ? `1 version, ${lowest}` : `${sold.length} versions from ${lowest}`
}

function factsOf(product: Product, brand: string, category: string): [string, ReactNode][] {
  return [
    ['Brand', brand],
    ['Category', category],
    ['Model number', product.modelNumber],
    ['Warranty', product.warrantyMonths && inMonths(product.warrantyMonths)],
    ['In the box', inPieces(product.pieces)],
    ['HSN code', product.hsnCode],
    ['GST rate', product.gstRateBps != null && `${percentOf(product.gstRateBps)}%`],
    ['Country where it was made', product.countryOfOrigin && countryName(product.countryOfOrigin)],
    ['Manufacturer or importer', product.maker],
    [
      'Web address',
      // For everybody else it is not there before that.
      product.status === 'PUBLISHED' ? (
        <TextLink key="page" href={`/p/${product.slug}` as Route}>
          {`/p/${product.slug}`}
        </TextLink>
      ) : (
        `/p/${product.slug}`
      ),
    ],
  ]
}

function Missing({ product }: { product: Product }) {
  return (
    <Box label="What it still needs">
      <p className="text-sm">{`Before shoppers can see it, it needs ${needsInWords(product.missing)}.`}</p>
    </Box>
  )
}

/** Such as "its HSN code, its GST rate and a picture". */
function needsInWords(missing: Product['missing']): string {
  const words = missing.map((what) => NEEDS[what])
  return words.length < 2
    ? (words[0] ?? '')
    : `${words.slice(0, -1).join(', ')} and ${words.at(-1)}`
}

/** Taking it off sale stands apart, last on the page; one that is not sold any more can be put on sale again. */
function IfItMustGo({ product }: { product: Product }) {
  if (product.status === 'ARCHIVED') {
    return (
      <Box title="Not sold any more">
        <p className="text-sm">
          Shoppers do not find it. Its orders and invoices stay. Put it on sale again when it comes
          back.
        </p>
        <SaleButton product={product} />
      </Box>
    )
  }
  return (
    <Box title="If it must go">
      <p className="text-sm">
        Shoppers do not find it any more. Its orders and invoices stay, and you can put it on sale
        again.
      </p>
      <SaleButton product={product} />
    </Box>
  )
}

function Pictures({ product: { pictures } }: { product: Product }) {
  if (pictures.length === 0) {
    return <p className="text-sm text-muted-foreground">None yet. The first one stands in lists.</p>
  }
  return (
    <ul className="flex flex-wrap gap-4">
      {pictures.map(({ picture, files, alt, value }) => (
        <li key={picture} className="w-28 space-y-1 text-sm break-words">
          <ProductPicture
            files={files}
            alt={alt}
            sizes="7rem"
            className="rounded-md border border-border"
          />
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
        <TextLink href={`/admin/categories/${product.category}` as Route}>Add them there</TextLink>
      </p>
    )
  }
  return (
    <Facts
      facts={product.specifications.map((value) => {
        const field = facts.find(({ id }) => id === value.field)
        return [field?.label ?? '', textOf(value, field?.unit ?? null)]
      })}
    />
  )
}

/** The last step of a draft: each part, done or what it still needs, and the step that comes next. */
function CheckAndSell({ found, brand }: { found: Found; brand: string }) {
  const { product, category, facts } = found
  const next = firstMissing(product)
  const parts: { step: Step; sentence: string }[] = [
    { step: 0, sentence: aboutIt(product, brand, category.name) },
    { step: 1, sentence: versionsSentence(product) },
    { step: 2, sentence: picturesOf(product) },
    {
      step: 3,
      sentence:
        facts.length === 0
          ? 'Its category asks for none.'
          : `${knownOf(product, facts)} of ${facts.length} known. Shoppers see only those.`,
    },
  ]
  return (
    <div className="max-w-3xl space-y-6">
      <Box title="Is everything there?">
        <ul className="divide-y divide-border">
          {parts.map(({ step, sentence }) => {
            const done = isDone(step, product, facts)
            return (
              <li key={step} className="flex items-start gap-3 py-3 first:pt-0 last:pb-0">
                <span
                  aria-hidden
                  className={`mt-0.5 flex size-6 shrink-0 items-center justify-center rounded-full ${done ? 'bg-primary-dark text-primary-foreground' : 'border-2 border-border'}`}
                >
                  {done && <Check className="size-3.5" />}
                </span>
                <div className="min-w-0 grow">
                  <p className="font-medium">
                    {STEPS[step].name}
                    <span className="sr-only">{done ? ', done' : ', to do'}</span>
                  </p>
                  <p className="text-sm text-muted-foreground">{sentence}</p>
                </div>
                <ChangeLink
                  href={stepAddress(product.id, step)}
                  what={STEPS[step].name.toLowerCase()}
                />
              </li>
            )
          })}
        </ul>
      </Box>
      <section
        aria-label="Next step"
        className="space-y-3 rounded-xl border-2 border-primary-dark bg-card p-4 lg:p-6"
      >
        <p className="text-sm font-semibold text-secondary-foreground">Next step</p>
        {next === null ? (
          <>
            <h2 className="font-heading text-xl font-semibold lg:text-2xl">Put it on sale</h2>
            <p>
              Nothing is missing. Shoppers see it at once. Until its units have arrived, they read
              &quot;Out of stock&quot;.
            </p>
            <div className="flex flex-wrap items-start gap-3">
              <SaleButton product={product} />
              <Link
                href={unitsArrived(product)}
                className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}
              >
                Units arrived already
              </Link>
            </div>
          </>
        ) : (
          <>
            <h2 className="font-heading text-xl font-semibold lg:text-2xl">
              Before it can go on sale
            </h2>
            <p>{`It still needs ${needsInWords(product.missing)}.`}</p>
            <Link
              href={stepAddress(product.id, next)}
              className={buttonStyle({ size: 'phoneWide' })}
            >
              {`Go to ${STEPS[next].name}`}
            </Link>
          </>
        )}
      </section>
      {!product.wasShown && <DeleteProduct product={product} />}
    </div>
  )
}

function aboutIt(product: Product, brand: string, category: string): string {
  const needed = product.missing.filter((what) => what !== 'VERSION' && what !== 'PICTURE')
  return needed.length === 0 ? `${brand}, ${category}` : `Still needed: ${needsInWords(needed)}.`
}

function versionsSentence(product: Product): string {
  if (product.missing.includes('VERSION')) return `Still needed: ${NEEDS.VERSION}.`
  return versionsInWords(product)
}

function picturesOf({ pictures, missing }: Product): string {
  if (missing.includes('PICTURE')) return `Still needed: ${NEEDS.PICTURE}.`
  return pictures.length === 1 ? '1 picture' : `${pictures.length} pictures`
}

/** The stock of its only version, or the list of its versions, each with its stock. */
function unitsArrived({ id, skus }: Product): Route {
  return (
    skus.length === 1
      ? `/admin/products/${id}/versions/${skus[0]!.id}/stock`
      : `/admin/products/${id}/versions`
  ) as Route
}
