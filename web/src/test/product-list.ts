import type { components } from '@/lib/api/schema'

type Schemas = components['schemas']
export type Card = Schemas['ProductListCard']
export type List = Schemas['ProductListView']

/** Made up, like everything here. */
export const PHONE: Card = {
  slug: 'samsung-galaxy-a56',
  name: 'Galaxy A56',
  brand: 'Samsung',
  category: { slug: 'phones', name: 'Phones' },
  countryOfOrigin: 'IN',
  picture: {
    files: [{ address: 'https://media.polluxkart.com/a-320.jpg', width: 320, height: 240 }],
    alt: 'Galaxy A56 from the front',
  },
  pricePaise: 2999900,
  severalPrices: true,
  mrpPaise: 3499900,
  discountPercent: 14,
}

/** As many as somebody needs, each with an address of its own. */
export const phones = (many: number): Card[] =>
  Array.from({ length: many }, (_, place) => ({ ...PHONE, slug: `phone-${place}` }))

export const NO_FILTERS: List['filters'] = {
  price: null,
  brands: [],
  categories: [],
  countries: [],
  specs: [],
}

/** What the API answers about the products of a category or a search. */
export const listOf = (items: Card[], more: Partial<List> = {}): List => ({
  items,
  page: 1,
  size: 24,
  totalItems: items.length,
  totalPages: items.length === 0 ? 0 : 1,
  filters: {
    price: { lowestPaise: 2999900, highestPaise: 3299950 },
    brands: [
      { slug: 'nothing', name: 'Nothing', products: 4 },
      { slug: 'samsung', name: 'Samsung', products: 12 },
    ],
    categories: [{ slug: 'phones', name: 'Phones', products: 16 }],
    countries: [
      { value: 'CN', products: 5 },
      { value: 'IN', products: 11 },
    ],
    specs: [],
  },
  ...more,
})
