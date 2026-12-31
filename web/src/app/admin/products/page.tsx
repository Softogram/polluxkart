import { Package, Plus } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Form from 'next/form'
import Link from 'next/link'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Field, Input, Select } from '@/components/ui/Field'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { serverApi } from '@/lib/api/server'
import type { Category } from '@/lib/category'
import { filtersIn } from '@/lib/filters'
import { formatPaise } from '@/lib/format'
import { STATUS, withPath, type Product } from '@/lib/product'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { CARDS, MainLink, TABLE, Tabs, TD, TD_NUMBER, TH, TH_NUMBER, Thumb } from '../Look'
import { PageTitle } from '../PageTitle'
import { readCategoriesAndBrands } from './read'

export const metadata: Metadata = {
  title: 'Products',
  description: `The products of ${SHOP_NAME}, for the people who run it.`,
}

type Brand = components['schemas']['BrandAdminView']

export default async function ProductsPage({ searchParams }: PageProps<'/admin/products'>) {
  const known = { text: '', status: '', category: '', brand: '', page: '1' }
  const filters = filtersIn(await searchParams, known)
  let found, categories, brands
  try {
    ;[found, { categories, brands }] = await Promise.all([
      unwrap(
        serverApi.GET('/api/v1/admin/catalog/products', {
          params: {
            query: {
              text: filters.get('text') ?? undefined,
              status: (filters.get('status') as Product['status'] | null) ?? undefined,
              category: filters.get('category') ?? undefined,
              brand: filters.get('brand') ?? undefined,
              page: Number(filters.get('page') ?? 1),
            },
          },
        }),
      ),
      readCategoriesAndBrands(),
    ])
  } catch (error) {
    return <PageFailed error={error} page={`/admin/products?${filters}`} />
  }

  const { items, totalItems } = found
  if (totalItems === 0 && filters.size === 0) {
    return (
      <AdminFrame>
        <PageTitle title="Products" line={LINE} />
        <Nothing isReady={categories.length > 0 && brands.length > 0} />
      </AdminFrame>
    )
  }
  const status = filters.get('status')
  return (
    <AdminFrame>
      <PageTitle
        title="Products"
        line={LINE}
        aside={
          <MainLink href="/admin/products/new">
            <Plus aria-hidden />
            Add a product
          </MainLink>
        }
      />
      <Tabs
        label="Products by state"
        tabs={TABS.map(({ text, value }) => ({
          text,
          href: pageWith(withoutPage(filters), 'status', value),
          isShown: status === (value ?? null),
        }))}
      />
      <Filters filters={filters} categories={categories} brands={brands} />
      {items.length === 0 ? (
        <NoMatches
          filters={inWords(filters, categories, brands)}
          withoutFilters="/admin/products"
        />
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            {totalItems === 1 ? 'One product' : `${totalItems.toLocaleString('en-IN')} products`}
          </p>
          <Table products={items} />
          <Cards products={items} />
          <Pages
            page={found.page}
            last={found.totalPages}
            addressOf={(page) => pageWith(filters, 'page', String(page))}
          />
        </>
      )}
    </AdminFrame>
  )
}

const LINE = 'What the shop sells. Open one to change it, or to see its stock.'

/** Shortcuts of the state, which the search keeps (#426). A draft opens at its last step, "Check and sell". */
const TABS: { text: string; value?: Product['status'] }[] = [
  { text: 'All' },
  { text: STATUS.PUBLISHED.text, value: 'PUBLISHED' },
  { text: 'Drafts', value: 'DRAFT' },
  { text: STATUS.ARCHIVED.text, value: 'ARCHIVED' },
]

type Line = components['schemas']['ProductAdminItem']

function Nothing({ isReady }: { isReady: boolean }) {
  const next = isReady
    ? ({ href: '/admin/products/new', text: 'Add a product' } as const)
    : ({ href: '/admin', text: 'To the categories and brands' } as const)
  return (
    <Empty icon={Package} title="No product yet" next={next}>
      {isReady
        ? 'Add the first one. Shoppers see it only after you put it on sale.'
        : 'Every product has a category and a brand, so add one of each first.'}
    </Empty>
  )
}

interface FiltersProps {
  filters: URLSearchParams
  categories: Category[]
  brands: Brand[]
}

function Filters({ filters, categories, brands }: FiltersProps) {
  const status = filters.get('status')
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/products"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      {status !== null && <input type="hidden" name="status" value={status} />}
      <Field label="Name, model or code">
        {(field) => (
          <Input {...field} type="search" name="text" defaultValue={filters.get('text') ?? ''} />
        )}
      </Field>
      <Field label="Category">
        {(field) => (
          <Select {...field} name="category" defaultValue={filters.get('category') ?? ''}>
            <option value="">All</option>
            {withPath(categories).map(({ id, path }) => (
              <option key={id} value={id}>
                {path}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field label="Brand">
        {(field) => (
          <Select {...field} name="brand" defaultValue={filters.get('brand') ?? ''}>
            <option value="">All</option>
            {brands.map(({ id, name }) => (
              <option key={id} value={id}>
                {name}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Button type="submit" kind="outline">
        Search
      </Button>
    </Form>
  )
}

/** On a laptop: one row for each product. */
function Table({ products }: { products: Line[] }) {
  return (
    <table className={TABLE}>
      <caption className="sr-only">Products, the newest first</caption>
      <thead>
        <tr>
          {['Product', 'Brand', 'Category'].map((head) => (
            <th key={head} scope="col" className={TH}>
              {head}
            </th>
          ))}
          <th scope="col" className={TH_NUMBER}>
            Versions
          </th>
          <th scope="col" className={TH_NUMBER}>
            Price
          </th>
          <th scope="col" className={TH}>
            State
          </th>
        </tr>
      </thead>
      <tbody>
        {products.map((product) => (
          <tr key={product.id}>
            <td className={TD}>
              <div className="flex items-center gap-3">
                <Thumb picture={product.picture} size="row" />
                <span className="font-medium wrap-anywhere">
                  <TextLink href={`/admin/products/${product.id}`} standsAlone>
                    {product.name}
                  </TextLink>
                </span>
              </div>
            </td>
            <td className={TD}>{product.brand}</td>
            <td className={TD}>{product.category}</td>
            <td className={TD_NUMBER}>{product.versions || 'None yet'}</td>
            <td className={TD_NUMBER}>{fromPrice(product)}</td>
            <td className={TD}>
              <State status={product.status} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** On a phone: a card for each product, which leads to it as a whole. */
function Cards({ products }: { products: Line[] }) {
  return (
    <ul aria-label="Products, the newest first" className={CARDS}>
      {products.map((product) => (
        <li key={product.id} className="relative flex items-center gap-3 p-4 text-sm">
          <Thumb picture={product.picture} size="card" />
          <div className="min-w-0 grow space-y-1">
            <p className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
              {/* In a span, so that the link stays a part of the text: the whole card is what a thumb hits. */}
              <span className="wrap-anywhere">
                <Link
                  href={`/admin/products/${product.id}`}
                  className="font-semibold text-foreground underline decoration-primary-dark underline-offset-4 before:absolute before:inset-0"
                >
                  {product.name}
                </Link>
              </span>
              <State status={product.status} />
            </p>
            <p>{`${product.brand}, ${product.category}`}</p>
            <p>{priceOf(product.versions, product.lowestPricePaise ?? null)}</p>
          </div>
        </li>
      ))}
    </ul>
  )
}

function State({ status }: { status: Product['status'] }) {
  const { text, badge } = STATUS[status]
  return <Badge kind={badge}>{text}</Badge>
}

/** Such as "from ₹9,999", for the column "Price", or nothing without a version. */
function fromPrice({ versions, lowestPricePaise }: Line): string {
  if (lowestPricePaise == null) return ''
  return versions === 1 ? formatPaise(lowestPricePaise) : `from ${formatPaise(lowestPricePaise)}`
}

/** Such as "2 versions from ₹9,999". */
function priceOf(versions: number, lowest: number | null): string {
  if (lowest === null) return 'No version yet'
  return versions === 1 ? formatPaise(lowest) : `${versions} versions from ${formatPaise(lowest)}`
}

/** A tab starts at the first page. */
function withoutPage(filters: URLSearchParams): URLSearchParams {
  const others = new URLSearchParams(filters)
  others.delete('page')
  return others
}

/** The same list with another value of one filter, or without it. */
function pageWith(filters: URLSearchParams, name: string, value?: string): Route {
  const others = [...filters].filter(([other]) => other !== name)
  const address = new URLSearchParams(value === undefined ? others : [...others, [name, value]])
  return address.size === 0 ? '/admin/products' : `/admin/products?${address}`
}

function inWords(
  filters: URLSearchParams,
  categories: Category[],
  brands: Brand[],
): ChosenFilter[] {
  const nameIn = (all: { id: string; name: string }[]) => (id: string) =>
    all.find((one) => one.id === id)?.name ?? id
  const words: Record<string, (value: string) => string> = {
    text: (text) => text,
    status: (status) => STATUS[status as Product['status']].text,
    category: nameIn(categories),
    brand: nameIn(brands),
    page: (page) => `Page ${page}`,
  }
  return Object.entries(words).flatMap(([name, textOf]) => {
    const value = filters.get(name)
    return value === null ? [] : { text: textOf(value), without: pageWith(filters, name) }
  })
}
