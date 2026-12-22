import { Package } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Form from 'next/form'
import Link from 'next/link'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button, buttonStyle } from '@/components/ui/Button'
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
        <h1 className="text-2xl font-bold">Products</h1>
        <Nothing isReady={categories.length > 0 && brands.length > 0} />
      </AdminFrame>
    )
  }
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Products</h1>
      <Link href="/admin/products/new" className={buttonStyle()}>
        Add a product
      </Link>
      <Filters filters={filters} categories={categories} brands={brands} />
      {items.length === 0 ? (
        <NoMatches
          filters={inWords(filters, categories, brands)}
          withoutFilters="/admin/products"
        />
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            {totalItems === 1 ? 'One product' : `${totalItems} products`}
          </p>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {items.map((product) => (
              <Entry key={product.id} product={product} />
            ))}
          </ul>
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
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/products"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      <Field label="Name, model or code">
        {(field) => (
          <Input {...field} type="search" name="text" defaultValue={filters.get('text') ?? ''} />
        )}
      </Field>
      <Field label="State">
        {(field) => (
          <Select {...field} name="status" defaultValue={filters.get('status') ?? ''}>
            <option value="">All</option>
            {Object.entries(STATUS).map(([value, { text }]) => (
              <option key={value} value={value}>
                {text}
              </option>
            ))}
          </Select>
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

function Entry({ product }: { product: components['schemas']['ProductSummary'] }) {
  const { id, name, brand, category, status, versions, lowestPricePaise } = product
  const { text, badge } = STATUS[status]
  return (
    <li className="space-y-1 px-4 py-3 break-words">
      <p>
        <TextLink href={`/admin/products/${id}`}>{name}</TextLink>{' '}
        <Badge kind={badge}>{text}</Badge>
      </p>
      <p className="text-sm text-muted-foreground">
        {brand} · {category} · {priceOf(versions, lowestPricePaise ?? null)}
      </p>
    </li>
  )
}

function priceOf(versions: number, lowest: number | null): string {
  if (lowest === null) return 'no version yet'
  return versions === 1 ? formatPaise(lowest) : `${versions} versions from ${formatPaise(lowest)}`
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
