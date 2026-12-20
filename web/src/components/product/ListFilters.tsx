import { ChevronDown } from 'lucide-react'
import { Checkbox, Field, Input, Select } from '@/components/ui/Field'
import type { Found, Order, Place, Spec } from '@/lib/api/product-list'
import { countryName } from '@/lib/country'
import { AMOUNT, amountOf } from '@/lib/format'
import { FilterForm } from './FilterForm'

const ORDERS: Record<Order, string> = {
  newest: 'Newest first',
  price_asc: 'Price, lowest first',
  price_desc: 'Price, highest first',
  country: 'Country of origin, A to Z',
}

interface Props {
  place: Place
  filters: URLSearchParams
  list: Found['list']
}

/** Every filter that the API offers for this list, each choice with the number of products behind it. */
export function ListFilters({ place, filters, list }: Props) {
  const { price, brands, categories, countries, specs } = list.filters
  const chosen = (name: string) => filters.getAll(name)
  return (
    <FilterForm place={place} filters={filters.toString()} total={list.totalItems}>
      <div className="space-y-4 pb-4">
        <SortBy place={place} chosen={filters.get('sort') ?? ''} />
        <div className="grid grid-cols-2 gap-3">
          <Amount
            label="Lowest price"
            name="minPrice"
            filters={filters}
            example={price?.lowestPaise}
          />
          <Amount
            label="Highest price"
            name="maxPrice"
            filters={filters}
            example={price?.highestPaise}
          />
        </div>
      </div>
      {!('brand' in place) && (
        <Choices title="Brand" name="brand" chosen={chosen('brand')} isOpen>
          {brands.map(({ slug, name, products }) => ({ value: slug, text: name, products }))}
        </Choices>
      )}
      {!('category' in place) && (
        <Choices
          title="Category"
          name="category"
          chosen={chosen('category')}
          isOpen={'brand' in place}
        >
          {categories.map(({ slug, name, products }) => ({ value: slug, text: name, products }))}
        </Choices>
      )}
      <Choices title="Country of origin" name="country" chosen={chosen('country')}>
        {countries.map(({ value, products }) => ({ value, text: countryName(value), products }))}
      </Choices>
      {specs.map((spec) => (
        <Choices key={spec.key} title={spec.label} name="spec" chosen={chosen('spec')}>
          {spec.choices.map(({ value, products }) => ({
            value: `${spec.key}:${value}`,
            text: choiceInWords(spec, value),
            products,
          }))}
        </Choices>
      ))}
    </FilterForm>
  )
}

/** Such as "Yes" or "6.1 inches". */
export function choiceInWords({ kind, unit }: Pick<Spec, 'kind' | 'unit'>, value: string): string {
  if (kind === 'YES_NO') return value === 'true' ? 'Yes' : 'No'
  return unit ? `${value} ${unit}` : value
}

function SortBy({ place, chosen }: { place: Place; chosen: string }) {
  const { newest, ...others } = ORDERS
  return (
    <Field label="Sort by">
      {(field) => (
        // A list of the browser does not notice that another choice is the right one now.
        <Select key={chosen} {...field} name="sort" defaultValue={chosen}>
          {'search' in place && <option value="">Best match first</option>}
          <option value={'search' in place ? 'newest' : ''}>{newest}</option>
          {Object.entries(others).map(([order, text]) => (
            <option key={order} value={order}>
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
  filters: URLSearchParams
  example: number | undefined
}

function Amount({ label, name, filters, example }: AmountProps) {
  return (
    <Field label={`${label} in rupees`}>
      {(field) => (
        <Input
          {...field}
          name={name}
          defaultValue={filters.get(name) ?? ''}
          inputMode="decimal"
          pattern={AMOUNT}
          title="An amount, such as 29999"
          placeholder={example === undefined ? undefined : amountOf(example)}
        />
      )}
    </Field>
  )
}

interface ChoicesProps {
  title: string
  name: string
  chosen: string[]
  /** Others open when something in them is chosen. */
  isOpen?: boolean
  children: { value: string; text: string; products: number }[]
}

/** Two choices mean "one or the other". */
function Choices({ title, name, chosen, isOpen = false, children }: ChoicesProps) {
  if (children.length === 0) return null
  return (
    <details
      open={isOpen || children.some(({ value }) => chosen.includes(value))}
      className="group border-t border-border"
    >
      <summary className="flex min-h-11 cursor-pointer items-center justify-between gap-2 text-sm font-medium">
        <span className="min-w-0 break-words">{title}</span>
        <ChevronDown
          aria-hidden
          className="size-4 shrink-0 transition-transform group-open:rotate-180"
        />
      </summary>
      <fieldset aria-label={title} className="min-w-0 pb-2">
        {children.map(({ value, text, products }) => (
          <Checkbox
            key={value}
            name={name}
            value={value}
            defaultChecked={chosen.includes(value)}
            label={`${text} (${products})`}
          />
        ))}
      </fieldset>
    </details>
  )
}
