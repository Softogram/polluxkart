import { SHOP_NAME } from '@/lib/shop'
import type { components } from './api/schema'
import { countryName } from './country'
import { rupeesOf } from './format'
import { choiceInWords, inMonths } from './product'
import { averageInWords } from './review-words'
import {
  choicesOf,
  fullName,
  pageOfProduct,
  picturesOf,
  type ShownProduct,
  type Version,
} from './product-page'
import { pageOf } from './api/product-list'

/** As many facts as fit below a title in a search engine. No price, because others keep this text for weeks. */
export function inShort(product: ShownProduct): string {
  const { specifications, warrantyMonths, countryOfOrigin } = product
  const facts = [
    ...specifications.flatMap(({ label, value, ...kind }) =>
      value == null ? [] : [`${label}: ${choiceInWords(kind, value)}.`],
    ),
    ...(warrantyMonths ? [`${inMonths(warrantyMonths)} warranty.`] : []),
    `Country of origin: ${countryName(countryOfOrigin)}.`,
  ]
  const [from, most] = [` from ${SHOP_NAME}, a family business in India.`, 160]
  const start = shortened(fullName(product), most - from.length) + from
  return facts.reduce((text, fact) => {
    const longer = `${text} ${fact}`
    return longer.length <= most ? longer : text
  }, start)
}

const shortened = (text: string, most: number) =>
  text.length <= most ? text : `${text.slice(0, most - 1).trimEnd()}…`

/**
 * What the page shows, in the words of schema.org, which search engines agreed on. They compare it with the
 * page, so it says nothing that is not there: no stars before the page has them, and no word about stock when
 * nobody could say.
 *
 * @param site where people reach the website, because every address here must be a whole one
 * @param inStock what the page says about the stock of this version, from the same answer
 * @param rating the sums of the published reviews that the page shows, and nothing while it shows none
 */
export function dataOf(
  product: ShownProduct,
  version: Version,
  site: string,
  inStock: boolean | undefined,
  rating?: components['schemas']['ReviewSummary'] | null,
) {
  const at = (address: string) => new URL(address, site).href
  const { slug, brand, categories, modelNumber } = product
  const path = [
    ...categories.map((category) => ({
      name: category.name,
      item: at(pageOf({ category: category.slug })),
    })),
    { name: fullName(product), item: at(pageOfProduct(slug)) },
  ]
  return {
    '@context': 'https://schema.org',
    '@graph': [
      {
        '@type': 'Product',
        name: fullName(product),
        description: inShort(product),
        image: picturesOf(product, version).pictures.map(({ files }) => at(files.at(-1)!.address)),
        brand: { '@type': 'Brand', name: brand.name },
        ...(modelNumber && { mpn: modelNumber }),
        ...(rating && {
          aggregateRating: {
            '@type': 'AggregateRating',
            ratingValue: averageInWords(rating.averageTenths),
            reviewCount: rating.count,
            bestRating: 5,
            worstRating: 1,
          },
        }),
        offers: {
          '@type': 'Offer',
          url: at(pageOfProduct(slug, choicesOf(product, version))),
          price: rupeesOf(version.pricePaise),
          priceCurrency: 'INR',
          ...(inStock !== undefined && {
            availability: `https://schema.org/${inStock ? 'InStock' : 'OutOfStock'}`,
          }),
        },
      },
      {
        '@type': 'BreadcrumbList',
        itemListElement: path.map((step, place) => ({
          '@type': 'ListItem',
          position: place + 1,
          ...step,
        })),
      },
    ],
  }
}
