import { X } from 'lucide-react'
import Link from 'next/link'
import type { ReactNode } from 'react'
import type { components } from '@/lib/api/schema'
import { comparisonOf, differ } from '@/lib/compare'
import { countryName } from '@/lib/country'
import { choiceInWords } from '@/lib/product'
import { pageOfProduct } from '@/lib/product-page'
import { Price } from './ProductCard'
import { ProductPicture } from './ProductPicture'

type Comparison = components['schemas']['ComparisonView']

/**
 * Products side by side. On a phone the table scrolls to the side, and the names of the rows stay. A row says
 * in words when the products differ in it, because not everybody sees its colour.
 */
export function ComparisonTable({ products, specifications }: Comparison) {
  const slugs = products.map(({ slug }) => slug)
  return (
    // Something that gets the focus must not end up below the names of the rows.
    <div className="scroll-pl-28 overflow-x-auto sm:scroll-pl-44">
      <table className="w-full table-fixed text-sm">
        <colgroup>
          <col className="w-28 sm:w-44" />
          {slugs.map((slug) => (
            <col key={slug} className="w-40 sm:w-48" />
          ))}
        </colgroup>
        <thead>
          {/* In a row of its own, or a screen reader would say it again with every value below. */}
          <tr>
            <td className="sticky left-0 bg-background" />
            {products.map(({ slug, name }) => (
              <td key={slug} className="px-2">
                <Link
                  href={comparisonOf(slugs.filter((one) => one !== slug))}
                  replace
                  scroll={false}
                  prefetch={false}
                  aria-label={`Remove ${name}`}
                  className="inline-flex min-h-11 items-center gap-1 underline-offset-4 -outline-offset-2 hover:underline"
                >
                  <X aria-hidden className="size-4" />
                  Remove
                </Link>
              </td>
            ))}
          </tr>
          <tr className="align-top">
            <td className="sticky left-0 bg-background" />
            {products.map(({ slug, name, brand, picture }) => (
              <th key={slug} scope="col" className="px-2 pb-4 text-left font-normal">
                <ProductPicture
                  files={picture.files}
                  alt=""
                  sizes="10rem"
                  className="w-full max-w-40"
                />
                <span className="block pt-2 text-xs tracking-wide break-words text-muted-foreground uppercase">
                  {brand}
                </span>{' '}
                <Link
                  href={pageOfProduct(slug)}
                  prefetch={false}
                  className="flex min-h-11 items-center font-medium break-words underline-offset-4 -outline-offset-2 hover:underline"
                >
                  <span className="min-w-0">{name}</span>
                </Link>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          <Row name="Price" isDifferent={differ(products.map(({ pricePaise }) => [pricePaise]))}>
            {products.map((product) => (
              <Price key={product.slug} product={product} isOnColour />
            ))}
          </Row>
          <Row
            name="Country of origin"
            isDifferent={differ(products.map(({ countryOfOrigin }) => [countryOfOrigin]))}
          >
            {products.map(({ countryOfOrigin }) => countryName(countryOfOrigin))}
          </Row>
        </tbody>
        {[...Map.groupBy(specifications, ({ group }) => group)].map(([group, rows]) => (
          <tbody key={group}>
            <tr>
              <th
                scope="rowgroup"
                colSpan={products.length + 1}
                className="px-2 pt-6 pb-2 text-left text-base font-semibold"
              >
                <span className="sticky left-2 inline-block max-w-full break-words">{group}</span>
              </th>
            </tr>
            {rows.map(({ label, values, ...kind }) => (
              <Row key={label} name={label} isDifferent={differ(values)}>
                {values.map((each) =>
                  each.length === 0
                    ? 'Not specified'
                    : // A choice such as "Green, matte" has a comma of its own.
                      each.map((value) => (
                        <span key={value} className="block">
                          {choiceInWords(kind, value)}
                        </span>
                      )),
                )}
              </Row>
            ))}
          </tbody>
        ))}
      </table>
    </div>
  )
}

interface RowProps {
  name: string
  isDifferent: boolean
  /** One for each product. */
  children: ReactNode[]
}

function Row({ name, isDifferent, children }: RowProps) {
  const ground = isDifferent ? 'bg-secondary' : 'bg-background'
  return (
    <tr className={`border-t border-border align-top ${ground}`}>
      <th
        scope="row"
        className={`sticky left-0 px-2 py-2 text-left font-normal break-words ${ground}`}
      >
        {name}
        {isDifferent && (
          <>
            {' '}
            <span className="block text-xs font-semibold">Different</span>
          </>
        )}
      </th>
      {children.map((value, place) => (
        <td key={place} className="px-2 py-2 break-words">
          {value}
        </td>
      ))}
    </tr>
  )
}
