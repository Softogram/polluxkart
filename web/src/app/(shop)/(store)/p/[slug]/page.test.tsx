// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { BottomBars } from '@/components/store/BottomBars'
import { readAgain } from '@/lib/chosen-to-compare'
import { forgetCart } from '@/lib/known-cart'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { cartOf, BLACK } from '@/test/cart'
import { watchSight, watchSizes } from '@/test/observers'
import { BLACK_128, BLACK_256, GALAXY, GREEN_256 } from '@/test/product'
import { NONE, THREE } from '@/test/reviews'
import ProductPage, { generateMetadata } from './page'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  notFound: () => {
    throw new Error('is not found')
  },
}))
// The page passes on who is asking, and never a cookie.
vi.mock('next/headers', () => ({
  headers: () => Promise.resolve(new Headers({ cookie: 'a=1', 'x-forwarded-for': '203.0.113.7' })),
}))

beforeEach(() => void vi.stubEnv('SITE_PUBLIC_URL', 'https://shop.test'))
afterEach(() => {
  cleanup()
  vi.unstubAllEnvs()
})

const PRODUCT = '/api/v1/products/{slug}'
const AVAILABILITY = '/api/v1/availability'
const REVIEWS = '/api/v1/reviews'

/** Every version in stock and no review, unless the test says otherwise. */
function shopWith(changes: Partial<typeof GALAXY> = {}, outOfStock: string[] = [], reviews = NONE) {
  const api = standInApi()
  api.answers('get', PRODUCT, { ...GALAXY, ...changes })
  api.answers('get', REVIEWS, reviews)
  api.answers('get', AVAILABILITY, (asked) => ({
    items: asked.getAll('sku').map((sku) => ({ sku, inStock: !outOfStock.includes(sku) })),
  }))
  return api
}

const at = (spec?: string | string[], slug = GALAXY.slug) => ({
  params: Promise.resolve({ slug }),
  searchParams: Promise.resolve(spec === undefined ? {} : { spec }),
})

const open = async (spec?: string | string[]) => render(await ProductPage(at(spec)))

/** What search engines read about the product. */
const dataIn = (script: Element) =>
  (JSON.parse(script.textContent) as { '@graph': object[] })['@graph'][0]

// The price comes first, and then whether it is in stock. A screen reader says both again for another version.
/** The regions that say what the version costs and whether it is in stock, and not what the heart did. */
const regions = () => {
  const heart = screen.getByRole('button', { name: /your wishlist$/ }).closest('div')!
  return screen.getAllByRole('status').filter((region) => !heart.contains(region))
}
const price = () => regions()[0]!.textContent
const stock = () => regions()[1]!.textContent
const alts = () => screen.getAllByRole('img').map((picture) => picture.getAttribute('alt'))
const details = () =>
  Object.fromEntries(
    screen
      .getAllByRole('term')
      .map((name) => [name.textContent, name.nextElementSibling!.textContent]),
  )

describe('the page of a product', () => {
  it('opens with the version whose price stands in the lists', async () => {
    const api = shopWith()

    await open()

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Galaxy A56')
    expect(price()).toBe('₹29,999MRP ₹34,99914% offInclusive of all taxes')
    // Beside the name, and outside the price block, which the bar of a phone stands in for.
    const heart = screen.getByRole('button', { name: 'Add Galaxy A56 to your wishlist' })
    expect(
      heart.closest('div.justify-between')!.contains(screen.getByRole('heading', { level: 1 })),
    ).toBe(true)
    expect(heart.closest('div.justify-between')!.textContent).not.toContain('₹')
    expect(screen.getByText('₹34,999').tagName).toBe('S')
    expect(alts()).toEqual(['In black', 'The box'])
    // The stock and the reviews at once.
    expect([...api.calls].sort()).toEqual([
      `GET /api/v1/availability?sku=${BLACK_128}&sku=${GREEN_256}&sku=${BLACK_256}`,
      'GET /api/v1/products/samsung-galaxy-a56',
      `GET /api/v1/reviews?product=${GALAXY.id}`,
    ])
  })

  // Only products of one category can be compared, and it is not the one around it.
  it('can be chosen to be compared with others of its own category', async () => {
    shopWith()
    await open()

    await userEvent.click(screen.getByRole('checkbox', { name: 'Compare Galaxy A56' }))

    expect(JSON.parse(sessionStorage.getItem('compare')!)).toMatchObject({
      category: GALAXY.categories.at(-1),
      products: [GALAXY.slug],
    })
    sessionStorage.clear()
    readAgain()
  })

  it('opens with the version of its address', async () => {
    shopWith()

    await open(['colour:Green, matte', 'storage:256 GB'])

    expect(price()).toContain('₹31,999.50')
    expect(alts()).toEqual(['In green', 'The box'])
  })

  it('understands a single choice too', async () => {
    shopWith()

    await open('colour:Green, matte')

    expect(price()).toContain('₹31,999.50')
  })

  // The law wants the MRP also when nobody saves anything. Crossed out, it would promise a lower price.
  it('shows the MRP when it is the price', async () => {
    shopWith()

    await open(['colour:Black', 'storage:256 GB'])

    expect(price()).toBe('₹32,999MRP ₹32,999Inclusive of all taxes')
    expect(document.querySelector('s')).toBeNull()
  })

  // These numbers do not fit together, so the page cannot have worked any of them out.
  it('shows the numbers of the API as they are', async () => {
    const [version] = GALAXY.versions
    shopWith({
      versions: [{ ...version!, pricePaise: 5000, mrpPaise: 10000, discountPercent: 7 }],
    })

    await open()

    expect(price()).toBe('₹50MRP ₹1007% offInclusive of all taxes')
  })

  it('leads to every other version, and says what else changes', async () => {
    shopWith()

    await open()

    const colours = within(screen.getByRole('group', { name: 'Colour' }))
    const [black, green] = colours.getAllByRole('link')
    expect(black!.textContent).toBe('Black')
    expect(black!.getAttribute('aria-current')).toBe('true')
    expect(green!.textContent).toBe('Green, mattewith 256 GB')
    expect(green!.getAttribute('aria-current')).toBeNull()
    expect(green!.getAttribute('href')).toBe(
      '/p/samsung-galaxy-a56?spec=colour%3AGreen%2C+matte&spec=storage%3A256+GB',
    )
    const sizes = within(screen.getByRole('group', { name: 'Storage' })).getAllByRole('link')
    expect(sizes.map((size) => size.textContent)).toEqual(['128 GB', '256 GB'])
  })

  it('offers no choice where there is none', async () => {
    const [version] = GALAXY.versions
    shopWith({
      options: [{ key: 'colour', label: 'Colour', values: ['Black'] }],
      versions: [{ ...version!, options: { colour: 'Black' } }],
    })

    await open()

    const colour = within(screen.getByRole('group', { name: 'Colour' }))
    expect(colour.getByText('Black')).toBeDefined()
    expect(colour.queryByRole('link')).toBeNull()
  })

  it('has a name for a version that says nothing about a choice', async () => {
    const [first, second] = GALAXY.versions
    shopWith({ versions: [first!, { ...second!, options: { colour: 'Black' } }] })

    await open()

    const storage = within(screen.getByRole('group', { name: 'Storage' }))
    expect(storage.getByRole('link', { name: 'Other' }).getAttribute('href')).toBe(
      '/p/samsung-galaxy-a56?spec=colour%3ABlack&spec=storage%3A',
    )
  })

  it('says so when it has only pictures of another version', async () => {
    shopWith({ pictures: GALAXY.pictures.filter(({ value }) => value === 'Green, matte') })

    await open()

    expect(alts()).toEqual(['In green'])
    expect(screen.getByText(/^We have no picture of this version yet/)).toBeDefined()
  })

  it('leads to the brand and to both categories', async () => {
    shopWith()

    await open()

    const links = screen
      .getAllByRole('link')
      .map((link) => [link.textContent, link.getAttribute('href')])
    expect(links).toContainEqual(['Samsung', '/brands/samsung'])
    expect(links).toContainEqual(['Electronics', '/c/electronics'])
    expect(links).toContainEqual(['Phones', '/c/phones'])
  })

  it('says what the law wants before somebody buys', async () => {
    shopWith({ pieces: 2 })

    await open()

    expect(details()).toEqual({
      'Kind of product': 'Phones',
      'Model number': 'SM-A566B',
      'In the box': '2 pieces',
      'Country of origin': 'India',
      'Manufacturer or importer': 'Acme Electronics, Pune 411001',
    })
  })

  it('groups the specifications, with units, and says what is not known', async () => {
    shopWith()

    await open()

    const rows = within(screen.getByRole('table'))
      .getAllByRole('row')
      .map((row) => [...row.children].map((cell) => cell.textContent))
    expect(rows).toEqual([
      ['Display'],
      ['Size', '6.7 inches'],
      ['Panel', 'Not specified'],
      ['General'],
      ['5G', 'No'],
    ])
    expect(screen.getByRole('rowheader', { name: 'Size' })).toBeDefined()
    const headings = document.querySelectorAll('th[scope=rowgroup]')
    expect([...headings].map((heading) => heading.textContent)).toEqual(['Display', 'General'])
  })

  it('leaves out what it has nothing to say about', async () => {
    shopWith({
      modelNumber: null,
      description: null,
      warrantyMonths: null,
      specifications: [{ ...GALAXY.specifications[0]!, value: null }],
    })

    await open()

    expect(screen.queryByRole('region', { name: 'About this product' })).toBeNull()
    expect(screen.queryByRole('region', { name: 'Specifications' })).toBeNull()
    expect(details()).not.toHaveProperty('Model number')
    expect(screen.queryByText(/warranty/)).toBeNull()
  })

  it('shows what an admin typed, and never runs it', async () => {
    const script = '<script>alert(1)</script><img src=x onerror=alert(1)>'
    shopWith({ name: `A56 ${script}`, description: `**Bright** ${script}` })

    await open()

    const [data, ...others] = document.querySelectorAll('script, img[src=x]')
    expect(others).toEqual([])
    expect(dataIn(data!)).toMatchObject({ name: `Samsung A56 ${script}` })
    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe(`A56 ${script}`)
    expect(screen.getByRole('region', { name: 'About this product' }).textContent).toContain(script)
  })
})

describe('whether it is in stock', () => {
  it('says so for the version of the address, and never how many', async () => {
    shopWith({}, [GREEN_256])

    await open()
    expect(stock()).toBe('In stock')
    cleanup()

    await open(['colour:Green, matte', 'storage:256 GB'])
    expect(stock()).toBe('Out of stock')
    expect(price()).toContain('₹31,999.50')
    expect(document.body.textContent).not.toMatch(/left|only|hurry/i)
  })

  // A chip that is greyed out would not say why, and its page says what else changes with it.
  it('lets everybody choose a version that is out of stock, and says why', async () => {
    shopWith({}, [GREEN_256, BLACK_256])

    await open()

    const colours = within(screen.getByRole('group', { name: 'Colour' })).getAllByRole('link')
    expect(colours.map((link) => link.textContent)).toEqual([
      'Black',
      'Green, mattewith 256 GBOut of stock',
    ])
    const sizes = within(screen.getByRole('group', { name: 'Storage' })).getAllByRole('link')
    expect(sizes.map((link) => link.textContent)).toEqual(['128 GB', '256 GBOut of stock'])
    expect(sizes[1]!.getAttribute('href')).toBe(
      '/p/samsung-galaxy-a56?spec=colour%3ABlack&spec=storage%3A256+GB',
    )
    expect(sizes[1]!.hasAttribute('aria-disabled')).toBe(false)
  })

  it('says it on the chosen chip too', async () => {
    shopWith({}, [BLACK_128])

    await open()

    const [black] = within(screen.getByRole('group', { name: 'Colour' })).getAllByRole('link')
    expect(black!.getAttribute('aria-current')).toBe('true')
    expect(black!.textContent).toBe('BlackOut of stock')
    expect(stock()).toBe('Out of stock')
  })

  // A product with many versions still asks once for each hundred.
  it('asks once for all versions', async () => {
    const versions = Array.from({ length: 30 }, (_, number) => ({
      ...GALAXY.versions[0]!,
      id: `version-${number}`,
      options: { colour: 'Black', storage: `${number} GB` },
    }))
    const api = shopWith({ versions })

    await open()

    expect(api.calls.filter((call) => call.startsWith('GET /api/v1/availability'))).toHaveLength(1)
  })

  it.each([
    ['internal_error', 500],
    ['rate_limited', 429],
  ] as const)('never claims stock when the API cannot say (%s)', async (code, status) => {
    const api = standInApi()
    api.answers('get', PRODUCT, GALAXY)
    api.answers('get', REVIEWS, NONE)
    api.refuses('get', AVAILABILITY, code, status)

    await open()

    expect(stock()).toBe(
      'We could not check the stock just now. Open the page again in a moment to see it.',
    )
    expect(price()).toContain('₹29,999')
    expect(document.body.textContent).not.toMatch(/in stock/i)
    expect(dataIn(document.querySelector('script')!)).not.toHaveProperty('offers.availability')
  })

  // Somebody may have added a version since the product was kept, and the API knows nothing of it yet.
  it('claims nothing for a version that the answer leaves out', async () => {
    const api = standInApi()
    api.answers('get', PRODUCT, GALAXY)
    api.answers('get', REVIEWS, NONE)
    api.answers('get', AVAILABILITY, { items: [{ sku: GREEN_256, inStock: true }] })

    await open()

    expect(stock()).toMatch(/^We could not check the stock just now/)
    const colours = within(screen.getByRole('group', { name: 'Colour' })).getAllByRole('link')
    expect(colours.map((link) => link.textContent)).toEqual(['Black', 'Green, mattewith 256 GB'])
  })
})

describe('putting it into the cart', () => {
  const button = () => screen.queryByRole('button', { name: 'Add to cart' })

  it('adds the version of the address, with the price that the page shows', async () => {
    const api = shopWith()
    api.answers('post', '/api/v1/cart/items', {
      lines: [],
      units: 1,
      subtotalPaise: 3199950,
      leftOut: 0,
    })

    await open(['colour:Green, matte', 'storage:256 GB'])
    await userEvent.click(button()!)

    await vi.waitFor(() =>
      expect(api.sent).toEqual([{ sku: GREEN_256, quantity: 1, priceSeenPaise: 3199950 }]),
    )
  })

  it('says why a version that is out of stock cannot go in', async () => {
    shopWith({}, [BLACK_128])

    await open()

    expect(button()).toBeNull()
    expect(
      screen.getByText(
        'This version cannot go into your cart while it is out of stock. Another one may be in stock.',
      ),
    ).toBeDefined()
  })

  // The server decides then, and says why when it cannot.
  it('offers the button when nobody could check the stock', async () => {
    const api = standInApi()
    api.answers('get', PRODUCT, GALAXY)
    api.answers('get', REVIEWS, NONE)
    api.refuses('get', AVAILABILITY, 'internal_error', 500)

    await open()

    expect(button()).not.toBeNull()
  })

  // "Added to your cart." of the black one would stand under the button of the green one.
  it('begins anew for another version', async () => {
    const api = shopWith()
    api.answers('post', '/api/v1/cart/items', cartOf([BLACK]))
    const { rerender } = await open()
    await userEvent.click(button()!)
    await vi.waitFor(() => expect(screen.getByText(/^Added to your cart\./)).toBeDefined())

    rerender(await ProductPage(at(['colour:Green, matte', 'storage:256 GB'])))

    expect(price()).toContain('₹31,999.50')
    expect(screen.queryByText(/^Added to your cart\./)).toBeNull()
    forgetCart()
  })
})

describe('the bar at the bottom of a phone', () => {
  let sight: ReturnType<typeof watchSight>
  beforeEach(() => {
    sight = watchSight()
    watchSizes()
  })
  afterEach(forgetCart)

  /** The page in the frame of the shop, which has the band at the bottom, after the shopper read on. */
  const openFar = async (spec?: string | string[]) => {
    render(
      <>
        {await ProductPage(at(spec))}
        <BottomBars>{null}</BottomBars>
      </>,
    )
    sight.isInSight(false)
    return screen.getByRole('region', { name: 'Price and cart' })
  }

  it('has the price of the version of the address, and adds that version with it', async () => {
    const api = shopWith()
    api.answers('post', '/api/v1/cart/items', cartOf([BLACK]))

    const bar = await openFar(['colour:Green, matte', 'storage:256 GB'])
    expect(bar.textContent).toMatch(/^₹31,999.50MRP ₹34,999Add to cart Samsung Galaxy A56/)
    expect(bar.className).not.toContain('invisible')
    await userEvent.click(within(bar).getByRole('button', { name: /^Add to cart/ }))

    await vi.waitFor(() =>
      expect(api.sent).toEqual([{ sku: GREEN_256, quantity: 1, priceSeenPaise: 3199950 }]),
    )
    // The price block's own button and its sentence stay as they were.
    expect(within(screen.getByRole('main')).queryByText(/^Added to your cart/)).toBeNull()
  })

  it('says that a version is out of stock, and has no button', async () => {
    shopWith({}, [GREEN_256])

    const bar = await openFar('colour:Green, matte')

    expect(bar.textContent).toBe('₹31,999.50MRP ₹34,999Out of stock')
    expect(within(bar).queryByRole('button')).toBeNull()
  })

  it('has the button when nobody could check the stock', async () => {
    const api = standInApi()
    api.answers('get', PRODUCT, GALAXY)
    api.answers('get', REVIEWS, NONE)
    api.refuses('get', AVAILABILITY, 'internal_error', 500)

    const bar = await openFar()

    expect(within(bar).getByRole('button', { name: /^Add to cart/ })).toBeDefined()
  })

  it('costs the API no call', async () => {
    const api = shopWith()

    await openFar()

    // The stock and the reviews at once.
    expect([...api.calls].sort()).toEqual([
      `GET /api/v1/availability?sku=${BLACK_128}&sku=${GREEN_256}&sku=${BLACK_256}`,
      'GET /api/v1/products/samsung-galaxy-a56',
      `GET /api/v1/reviews?product=${GALAXY.id}`,
    ])
  })
})

describe('a product that nobody can buy', () => {
  it('is not found', async () => {
    standInApi().refuses('get', PRODUCT, 'product_not_found', 404)

    await expect(ProductPage(at())).rejects.toThrow('is not found')
    await expect(generateMetadata(at())).rejects.toThrow('is not found')
  })

  it.each(['Galaxy', 'a%2Fb', '../admin', 'a b', '%00', `a${'b'.repeat(300)}`])(
    'costs the API nothing when no product can have the address %s',
    async (slug) => {
      const api = standInApi()

      await expect(ProductPage(at(undefined, slug))).rejects.toThrow('is not found')

      expect(api.calls).toEqual([])
    },
  )

  it('is something else than an API that does not answer', async () => {
    standInApi().refuses('get', PRODUCT, 'internal_error', 500)

    await expect(ProductPage(at())).rejects.toThrow('internal_error')
  })
})

describe('its reviews', () => {
  const part = () => screen.getByRole('region', { name: 'Reviews' })

  it('are none yet, with no star', async () => {
    shopWith()

    await open()

    expect(within(part()).getByRole('heading', { level: 2 }).textContent).toBe('Reviews')
    expect(part().textContent).toBe('ReviewsNo reviews yet.')
    expect(dataIn(document.querySelector('script')!)).not.toHaveProperty('aggregateRating')
  })

  it('are summed and shown, and search engines read the same sums', async () => {
    shopWith({}, [], THREE)

    await open()

    expect(within(part()).getByText('4.3 out of 5, from 3 reviews')).toBeDefined()
    expect(within(part()).getAllByRole('article')).toHaveLength(2)
    expect(dataIn(document.querySelector('script')!)).toMatchObject({
      aggregateRating: {
        '@type': 'AggregateRating',
        ratingValue: '4.3',
        reviewCount: 3,
        bestRating: 5,
        worstRating: 1,
      },
    })
  })

  it('may fail while the page opens, and then nothing claims a rating', async () => {
    const api = standInApi()
    api.answers('get', PRODUCT, GALAXY)
    api.answers('get', AVAILABILITY, { items: [] })
    api.refuses('get', REVIEWS, 'internal_error', 500)

    await open()

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Galaxy A56')
    expect(within(part()).getByText(/We could not load the reviews just now/)).toBeDefined()
    expect(dataIn(document.querySelector('script')!)).not.toHaveProperty('aggregateRating')
  })
})

describe('what search engines read', () => {
  it('is the name with its brand, some facts, and one address for all versions', async () => {
    shopWith()

    expect(await generateMetadata(at('colour:Black'))).toEqual({
      title: 'Samsung Galaxy A56',
      description: `Samsung Galaxy A56 from ${SHOP_NAME}, a family business in India. Size: 6.7 inches. 5G: No. 12 months warranty. Country of origin: India.`,
      alternates: { canonical: '/p/samsung-galaxy-a56' },
      openGraph: {
        siteName: SHOP_NAME,
        locale: 'en_IN',
        type: 'website',
        images: {
          url: 'https://media.shop.test/black-preview.jpg',
          width: 1200,
          height: 630,
          alt: 'In black',
        },
      },
    })
  })

  it('is a picture of the version that somebody sends', async () => {
    shopWith()

    const { openGraph } = await generateMetadata(at(['colour:Green, matte', 'storage:256 GB']))

    expect(openGraph!.images).toMatchObject({ alt: 'In green' })
  })

  it.each([
    [undefined, '29999.00', '₹29,999'],
    ['colour:Green, matte', '31999.50', '₹31,999.50'],
  ])('is the same price as on the page (%s)', async (spec, inData, onThePage) => {
    shopWith()

    await open(spec)

    expect(dataIn(document.querySelector('script')!)).toMatchObject({
      offers: { price: inData, priceCurrency: 'INR' },
    })
    expect(price()).toContain(onThePage)
  })

  it.each([
    [undefined, 'https://schema.org/InStock', 'In stock'],
    ['colour:Green, matte', 'https://schema.org/OutOfStock', 'Out of stock'],
  ])('is the same stock as on the page (%s)', async (spec, inData, onThePage) => {
    shopWith({}, [GREEN_256])

    await open(spec)

    expect(dataIn(document.querySelector('script')!)).toMatchObject({
      offers: { availability: inData },
    })
    expect(stock()).toBe(onThePage)
  })

  it.each([
    { name: 'A', brand: { slug: 'b', name: 'B' }, specifications: [], warrantyMonths: null },
    { name: 'Long '.repeat(24).trim() },
    { specifications: Array(30).fill(GALAXY.specifications[0]) as typeof GALAXY.specifications },
    {
      specifications: [
        { ...GALAXY.specifications[1]!, kind: 'TEXT' as const, value: 'long '.repeat(40) },
      ],
    },
  ])('fits below a title, whatever is known', async (changes) => {
    shopWith(changes)

    const { description } = await generateMetadata(at())

    expect(description).toMatch(/^.{40,160}$/)
    expect(description).toMatch(/[.…]$/)
  })
})
