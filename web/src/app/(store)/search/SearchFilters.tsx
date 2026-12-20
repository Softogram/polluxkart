import { ChevronDown } from 'lucide-react'
import Form from 'next/form'
import { Button } from '@/components/ui/Button'
import { Field, Input, Select } from '@/components/ui/Field'
import type { components } from '@/lib/api/schema'
import { countryName } from '@/lib/country'
import { AMOUNT, amountOf, formatPaise, paiseOf } from '@/lib/format'

type Offered = components['schemas']['ProductListFiltersView']

const ORDERS = {
  newest: 'Newest first',
  price_asc: 'Price, lowest first',
  price_desc: 'Price, highest first',
  country: 'Country of origin, A to Z',
}

/** In the address of the page. Prices are in rupees there, because people type them. */
export const FILTERS = {
  brand: '',
  category: '',
  country: '',
  minPrice: '',
  maxPrice: '',
  sort: '',
}

/** The same for the API. */
export function queryOf(filters: URLSearchParams) {
  const paise = (name: string) => {
    const typed = filters.get(name)
    return typed === null ? undefined : paiseOf(typed)
  }
  return {
    brand: filters.getAll('brand'),
    category: filters.getAll('category'),
    country: filters.getAll('country'),
    minPricePaise: paise('minPrice'),
    maxPricePaise: paise('maxPrice'),
    sort: (filters.get('sort') as keyof typeof ORDERS | null) ?? undefined,
  }
}

interface Props {
  text: string
  filters: URLSearchParams
  offered: Offered
}

/** It works without JavaScript too: it is a form that leads to the same page with another address. */
export function SearchFilters({ text, filters, offered }: Props) {
  const { brands, categories, countries, price } = offered
  const chosen = (name: string) => filters.get(name) ?? ''
  return (
    <details open={filters.size > 0} className="group rounded-lg border border-border">
      <summary className="flex min-h-11 cursor-pointer items-center justify-between px-4 text-sm font-medium">
        Filter and sort
        <ChevronDown aria-hidden className="size-4 transition-transform group-open:rotate-180" />
      </summary>
      <Form
        // The fields begin anew when the filters were cleared.
        key={`${text}?${filters}`}
        action="/search"
        aria-label="Filter and sort"
        className="grid items-end gap-4 p-4 sm:grid-cols-2 lg:grid-cols-3"
      >
        <input type="hidden" name="q" value={text} />
        <Choice label="Brand" name="brand" chosen={chosen('brand')} any="All brands">
          {brands.map(({ slug, name, products }) => [slug, `${name} (${products})`])}
        </Choice>
        <Choice label="Category" name="category" chosen={chosen('category')} any="All categories">
          {categories.map(({ slug, name, products }) => [slug, `${name} (${products})`])}
        </Choice>
        <Choice
          label="Country of origin"
          name="country"
          chosen={chosen('country')}
          any="All countries"
        >
          {countries.map(({ value, products }) => [value, `${countryName(value)} (${products})`])}
        </Choice>
        <Amount
          label="Lowest price in rupees"
          name="minPrice"
          typed={chosen('minPrice')}
          example={price?.lowestPaise}
        />
        <Amount
          label="Highest price in rupees"
          name="maxPrice"
          typed={chosen('maxPrice')}
          example={price?.highestPaise}
        />
        <Choice label="Sort by" name="sort" chosen={chosen('sort')} any="Best match first">
          {Object.entries(ORDERS)}
        </Choice>
        <Button type="submit" kind="outline">
          Show results
        </Button>
      </Form>
    </details>
  )
}

interface ChoiceProps {
  label: string
  name: string
  chosen: string
  any: string
  children: [value: string, text: string][]
}

function Choice({ label, name, chosen, any, children }: ChoiceProps) {
  return (
    <Field label={label}>
      {(field) => (
        <Select {...field} name={name} defaultValue={chosen}>
          <option value="">{any}</option>
          {children.map(([value, text]) => (
            <option key={value} value={value}>
              {text}
            </option>
          ))}
        </Select>
      )}
    </Field>
  )
}

interface AmountProps {
  label: string
  name: string
  typed: string
  example: number | undefined
}

function Amount({ label, name, typed, example }: AmountProps) {
  return (
    <Field label={label}>
      {(field) => (
        <Input
          {...field}
          name={name}
          defaultValue={typed}
          inputMode="decimal"
          pattern={AMOUNT}
          title="An amount, such as 29999"
          placeholder={example === undefined ? undefined : amountOf(example)}
        />
      )}
    </Field>
  )
}

/** What was chosen, for somebody who finds nothing because of it. */
export function inWords(filters: URLSearchParams, offered: Offered): string[] {
  // Anybody can write an address, and the name of a country that does not exist is an error.
  const countries = offered.countries.map(({ value }) => ({
    slug: value,
    name: countryName(value),
  }))
  const named = (name: string, all: { slug: string; name: string }[]) =>
    filters.getAll(name).map((slug) => all.find((one) => one.slug === slug)?.name ?? slug)
  const price = (name: string, before: string) =>
    filters.getAll(name).map((typed) => `${before} ${formatPaise(paiseOf(typed))}`)
  return [
    ...named('brand', offered.brands),
    ...named('category', offered.categories),
    ...named('country', countries),
    ...price('minPrice', 'From'),
    ...price('maxPrice', 'Up to'),
    ...filters.getAll('page').map((page) => `Page ${page}`),
  ]
}
