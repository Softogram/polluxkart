import { expect, it } from 'vitest'
import { GALAXY } from '@/test/product'
import { dataOf } from './product-data'
import { versionFor } from './product-page'

const SITE = 'https://polluxkart.com'

it('says in the words of search engines what the page shows', () => {
  const version = versionFor(GALAXY, ['colour:Green, matte'])

  expect(dataOf(GALAXY, version, SITE, true)).toEqual({
    '@context': 'https://schema.org',
    '@graph': [
      {
        '@type': 'Product',
        name: 'Samsung Galaxy A56',
        description:
          'Samsung Galaxy A56 from PolluxKart, a family business in India. Size: 6.7 inches. 5G: No. 12 months warranty. Country of origin: India.',
        // The whole ones, in the largest size, and first the one of this version.
        image: [
          'https://media.polluxkart.com/green-1280.jpg',
          'https://media.polluxkart.com/box-1280.jpg',
        ],
        brand: { '@type': 'Brand', name: 'Samsung' },
        mpn: 'SM-A566B',
        offers: {
          '@type': 'Offer',
          url: `${SITE}/p/samsung-galaxy-a56?spec=colour%3AGreen%2C+matte&spec=storage%3A256+GB`,
          price: '31999.50',
          priceCurrency: 'INR',
          availability: 'https://schema.org/InStock',
        },
      },
      {
        '@type': 'BreadcrumbList',
        itemListElement: [
          {
            '@type': 'ListItem',
            position: 1,
            name: 'Electronics',
            item: `${SITE}/c/electronics`,
          },
          { '@type': 'ListItem', position: 2, name: 'Phones', item: `${SITE}/c/phones` },
          {
            '@type': 'ListItem',
            position: 3,
            name: 'Samsung Galaxy A56',
            item: `${SITE}/p/samsung-galaxy-a56`,
          },
        ],
      },
    ],
  })
})

// On your own machine the shop itself hands out the pictures, so their addresses do not say where they are.
it('names whole addresses, and leaves out what is not known', () => {
  const [version] = GALAXY.versions
  const files = [{ address: '/pictures/a-1280.jpg', width: 1280, height: 960 }]
  const product = {
    ...GALAXY,
    modelNumber: null,
    options: [],
    pictures: [{ ...GALAXY.pictures[0]!, files }],
  }

  const [data] = dataOf(product, { ...version!, options: {} }, 'https://localhost:8443', undefined)[
    '@graph'
  ]

  expect(data).toMatchObject({
    image: ['https://localhost:8443/pictures/a-1280.jpg'],
    offers: { url: 'https://localhost:8443/p/samsung-galaxy-a56', price: '29999.00' },
  })
  expect(data).not.toHaveProperty('mpn')
})

// Search engines compare it with the page, and the page says nothing when nobody could tell.
it.each([
  [true, 'https://schema.org/InStock'],
  [false, 'https://schema.org/OutOfStock'],
  [undefined, undefined],
])('says about the stock what the page says (%s)', (inStock, availability) => {
  const [data] = dataOf(GALAXY, GALAXY.versions[0]!, SITE, inStock)['@graph']

  expect((data as { offers: object }).offers).toEqual({
    '@type': 'Offer',
    url: `${SITE}/p/samsung-galaxy-a56?spec=colour%3ABlack&spec=storage%3A128+GB`,
    price: '29999.00',
    priceCurrency: 'INR',
    ...(availability && { availability }),
  })
})
