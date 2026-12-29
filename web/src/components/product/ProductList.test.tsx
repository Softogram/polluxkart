// @vitest-environment jsdom
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { chosenAt, type Place } from '@/lib/api/product-list'
import type { Ratings } from '@/lib/reviews'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { listOf, NO_FILTERS, PHONE, phones, type List } from '@/test/product-list'
import { ProductList } from './ProductList'

const router = vi.hoisted(() => ({ replace: vi.fn() }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => router,
}))

afterEach(() => {
  cleanup()
  router.replace.mockClear()
})

const PHONES: Place = { category: 'phones' }
const PRODUCTS = '/api/v1/categories/{slug}/products'

const SPECS: List['filters']['specs'] = [
  {
    key: 'colour',
    label: 'Colour',
    kind: 'CHOICE',
    unit: null,
    choices: [{ value: 'Blue: dark', products: 3 }],
  },
  {
    key: 'screen',
    label: 'Screen',
    kind: 'NUMBER',
    unit: 'inches',
    choices: [{ value: '6.1', products: 2 }],
  },
  {
    key: 'five-g',
    label: '5G',
    kind: 'YES_NO',
    unit: null,
    choices: [
      { value: 'true', products: 9 },
      { value: 'false', products: 1 },
    ],
  },
]

const LIST = listOf([PHONE], { totalItems: 16 })
const WITH_SPECS = { ...LIST, filters: { ...LIST.filters, specs: SPECS } }

interface Given {
  place?: Place
  list?: List
  ratings?: Ratings
}

const listAt = (
  address: string,
  { place = PHONES, list = LIST, ratings = new Map() }: Given = {},
) => {
  const asked = Object.groupBy(new URLSearchParams(address), ([name]) => name)
  const filters = chosenAt(
    place,
    Object.fromEntries(
      Object.entries(asked).map(([name, all]) => [name, all!.map(([, value]) => value)]),
    ),
  )
  return <ProductList place={place} filters={filters} list={list} ratings={ratings} />
}
const show = (...like: Parameters<typeof listAt>) => render(listAt(...like))

const form = () => document.querySelector('form')!
const inForm = () => within(form())
const openPanel = () => userEvent.click(screen.getByRole('button', { name: /^Filter and sort/ }))
/** The panel may be closed, and only a browser knows that a laptop shows it all the same. */
const hidden = { hidden: true }
const box = (name: string) => inForm().getByRole<HTMLInputElement>('checkbox', { name, ...hidden })
const group = (name: string) => inForm().getByRole('group', { name, ...hidden })
const button = (name: string) => inForm().getByRole('button', { name, ...hidden })
const links = () => {
  const all = within(screen.getByRole('list', { name: 'Chosen filters' })).getAllByRole('link')
  return Object.fromEntries(
    all.map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
}

it('offers what the API offers, with its numbers, and names every choice as people do', () => {
  show('', { list: WITH_SPECS })

  const offered = [...form().querySelectorAll('fieldset')].map((each) => [
    each.getAttribute('aria-label'),
    within(each)
      .getAllByRole('checkbox', hidden)
      .map((choice) => (choice as HTMLInputElement).labels![0]!.textContent),
  ])
  expect(offered).toEqual([
    ['Brand', ['Nothing (4)', 'Samsung (12)']],
    ['Country of origin', ['China (5)', 'India (11)']],
    ['Colour', ['Blue: dark (3)']],
    ['Screen', ['6.1 inches (2)']],
    ['5G', ['Yes (9)', 'No (1)']],
  ])
  expect(inForm().getByLabelText<HTMLInputElement>('Lowest price in rupees').placeholder).toBe(
    '29999',
  )
  expect(inForm().getByLabelText('Highest price in rupees')).toHaveProperty(
    'placeholder',
    '32999.50',
  )
})

it.each<[string, Place, Record<string, boolean>]>([
  ['a category', PHONES, { Brand: true, 'Country of origin': false }],
  ['a brand', { brand: 'samsung' }, { Category: true, 'Country of origin': false }],
  ['a search', { search: 'a56' }, { Brand: true, Category: false, 'Country of origin': false }],
])('has its filters for %s, and opens the one that people want first', (_, place, expected) => {
  show('', { place })

  const groups = [...form().querySelectorAll('fieldset')].map((each) => [
    each.getAttribute('aria-label'),
    each.closest('details')!.open,
  ])
  expect(Object.fromEntries(groups)).toEqual(expected)
})

it('leaves out a filter without a choice', () => {
  show('', { list: { ...LIST, filters: NO_FILTERS } })

  expect(form().querySelectorAll('fieldset')).toHaveLength(0)
  expect(button('Show 16 results')).toBeTruthy()
})

it('shows in the form what the address says, and opens only those groups', () => {
  const address =
    'brand=samsung&brand=nothing&country=IN&spec=five-g:true&minPrice=10,000&sort=price_asc'
  show(address, { list: WITH_SPECS })

  const ticked = [...form().querySelectorAll<HTMLInputElement>('input:checked')].map(
    ({ value }) => value,
  )
  expect(ticked).toEqual(['nothing', 'samsung', 'IN', 'five-g:true'])
  expect(inForm().getByLabelText('Lowest price in rupees')).toHaveProperty('value', '10,000')
  expect(inForm().getByLabelText('Sort by')).toHaveProperty('value', 'price_asc')
  const isOpen = (name: string) => group(name).closest('details')!.open
  expect(['Brand', 'Country of origin', 'Colour', '5G'].map(isOpen)).toEqual([
    true,
    true,
    false,
    true,
  ])
})

it('is a form that the browser can send by itself', () => {
  show('brand=samsung', { place: { search: 'galaxy' } })

  expect(form().method).toBe('get')
  expect(new URL(form().action).pathname).toBe('/search')
  expect(Object.fromEntries(new FormData(form()) as never)).toEqual({
    q: 'galaxy',
    brand: 'samsung',
    sort: '',
    minPrice: '',
    maxPrice: '',
  })
})

it.each([
  ['a search', { search: 'galaxy' }, 'Best match first', 5, true],
  ['a category', PHONES, 'Newest first', 4, false],
])('puts %s first into the order that it has anyway', (_, place, first, many, hasCategories) => {
  show('', { place })

  const { options, value } = inForm().getByLabelText<HTMLSelectElement>('Sort by')
  expect([value, options[0]!.text, options.length]).toEqual(['', first, many])
  expect(inForm().queryByRole('group', { name: 'Category', ...hidden }) !== null).toBe(
    hasCategories,
  )
})

it('says how many products there will be, asks once for several ticks, and changes nothing yet', async () => {
  const api = standInApi()
  api.answers('get', PRODUCTS, listOf([PHONE], { totalItems: 7 }))
  show('sort=price_asc&page=2')
  await openPanel()
  expect(button('Show 16 results')).toBeTruthy()

  await userEvent.click(box('Samsung (12)'))
  await userEvent.click(box('India (11)'))
  await userEvent.type(inForm().getByLabelText('Highest price in rupees'), '30,000')

  expect(await inForm().findByRole('button', { name: 'Show 7 results', ...hidden })).toBeTruthy()
  expect(api.calls).toEqual([
    'GET /api/v1/categories/phones/products?brand=samsung&country=IN&maxPricePaise=3000000&sort=price_asc&page=1&size=1',
  ])
  expect(router.replace).not.toHaveBeenCalled()

  // The number belongs to what was chosen before.
  api.answers('get', PRODUCTS, listOf([PHONE]))
  await userEvent.click(box('Nothing (4)'))
  expect(button('Show results')).toBeTruthy()
  expect(await inForm().findByRole('button', { name: 'Show one result', ...hidden })).toBeTruthy()
})

it('lets somebody choose a card to compare, without opening it', async () => {
  show('')
  const card = within(screen.getByRole('article'))
  const box = card.getByRole('checkbox', { name: 'Compare Galaxy A56' })

  // The link fills the whole card, and a box inside of it would open the product.
  expect(box.closest('a')).toBeNull()
  await userEvent.click(box)

  expect(JSON.parse(sessionStorage.getItem('compare')!)).toMatchObject({
    category: PHONE.category,
    products: [PHONE.slug],
  })
  await userEvent.click(box)
})

it('has a heart on each card that stands above the link of the card, never inside it', () => {
  show('')
  const card = screen.getByRole('article')
  const heart = within(card).getByRole('button', { name: 'Add Galaxy A56 to your wishlist' })
  const link = within(card).getByRole('link', { name: 'Galaxy A56' })

  expect(heart.closest('a')).toBeNull()
  // The link covers the whole card, so the heart comes after it in the page and stands above it.
  expect(link.compareDocumentPosition(heart) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(heart.closest('.absolute')).not.toBeNull()
})

// C1 of issue 408: the picture reaches the card's edges, and the discount stands on its corner.
it('says the discount after the price, and shows it in lime above the picture, letting a press through', () => {
  show('')
  const card = screen.getByRole('article')
  const discount = within(card).getByText(/^\d+% off$/)

  // A screen reader says the price first, as before.
  expect(card.textContent).toMatch(/₹[\d,]+.*MRP.*\d+% off/)
  expect(discount.className).toContain('bg-accent text-accent-foreground')
  expect(discount.closest('.pointer-events-none.absolute')).not.toBeNull()
  expect(card.querySelector('img')!.parentElement).toBe(card)
})

describe('counting', () => {
  /** Longer than the form ever waits before it asks. */
  const aWhile = () => act(() => vi.advanceTimersByTimeAsync(5_000))
  const user = userEvent.setup({ advanceTimers: (by) => vi.advanceTimersByTime(by) })

  beforeEach(() => void vi.useFakeTimers({ shouldAdvanceTime: true }))
  afterEach(() => void vi.useRealTimers())

  it('needs no API when everything is as before', async () => {
    const api = standInApi()
    show('brand=samsung')
    await aWhile()

    await user.click(box('Samsung (12)'))
    await user.click(box('Samsung (12)'))
    await aWhile()

    expect(button('Show 16 results')).toBeTruthy()
    expect(api.calls).toEqual([])
  })

  it('does not ask about an amount that nobody can read', async () => {
    const api = standInApi()
    show('')
    await user.click(screen.getByRole('button', { name: 'Filter and sort' }))

    await user.type(inForm().getByLabelText('Lowest price in rupees'), 'cheap')
    await aWhile()
    await user.click(button('Show results'))

    expect(router.replace).not.toHaveBeenCalled()
    expect(api.calls).toEqual([])
  })

  it('believes the newest answer, and not the one that comes last', async () => {
    standInApi().answers('get', PRODUCTS, listOf([PHONE], { totalItems: 7 }))
    const { fetch } = globalThis
    vi.stubGlobal('fetch', async (request: Request) => {
      const isFirst = !request.url.includes('country')
      if (isFirst) await new Promise((arrived) => setTimeout(arrived, 2_000))
      return fetch(request)
    })
    show('')

    await user.click(box('Samsung (12)'))
    await act(() => vi.advanceTimersByTimeAsync(1_000))
    await user.click(box('India (11)'))
    await aWhile()

    expect(button('Show 7 results')).toBeTruthy()
  })
})

it('shows the products without a number when the API does not answer', async () => {
  const api = standInApi()
  api.refuses('get', PRODUCTS, 'rate_limited', 429)
  show('')

  await userEvent.click(box('Samsung (12)'))
  await waitFor(() => expect(api.calls).toHaveLength(1))
  await userEvent.click(button('Show results'))

  expect(router.replace).toHaveBeenCalledWith('/c/phones?brand=samsung')
})

it.each([
  ['of a category', PHONES, '/c/phones?brand=samsung&sort=price_desc'],
  [
    'of a search',
    { search: 'cables & more' },
    '/search?q=cables+%26+more&brand=samsung&sort=price_desc',
  ],
])(
  'leads to the address %s with what was chosen, and nothing empty',
  async (_, place, expected) => {
    const api = standInApi()
    api.answers('get', PRODUCTS, LIST)
    api.answers('get', '/api/v1/search', { correctedTo: null, list: LIST })
    show('page=3', { place })
    await openPanel()
    expect(screen.getByRole('dialog', { name: 'Filter and sort' })).toBeTruthy()

    await userEvent.click(box('Samsung (12)'))
    await userEvent.selectOptions(inForm().getByLabelText('Sort by'), 'Price, highest first')
    await userEvent.click(inForm().getByRole('button', { name: /^Show/ }))

    expect(router.replace.mock.calls).toEqual([[expected]])
    // Now the products are there.
    expect(screen.queryByRole('dialog')).toBeNull()
  },
)

it('names what is chosen above the products, and leads to the list without each of it', () => {
  show('brand=samsung&country=IN&spec=five-g:true&spec=colour:Blue: dark&sort=country&page=1', {
    list: WITH_SPECS,
  })

  expect(links()).toEqual({
    'Take away Samsung':
      '/c/phones?country=IN&sort=country&spec=colour%3ABlue%3A+dark&spec=five-g%3Atrue',
    'Take away India':
      '/c/phones?brand=samsung&sort=country&spec=colour%3ABlue%3A+dark&spec=five-g%3Atrue',
    'Take away Colour: Blue: dark':
      '/c/phones?brand=samsung&country=IN&sort=country&spec=five-g%3Atrue',
    'Take away 5G: Yes':
      '/c/phones?brand=samsung&country=IN&sort=country&spec=colour%3ABlue%3A+dark',
  })
  expect(screen.getByRole('button', { name: 'Filter and sort (4)' })).toBeTruthy()
  // The order is no filter.
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/c/phones?sort=country',
  )
})

it('needs no second way to take one filter away', () => {
  show('minPrice=500&page=2')

  expect(links()).toEqual({ 'Take away From ₹500': '/c/phones' })
  expect(screen.queryByRole('link', { name: 'Clear filters' })).toBeNull()
})

it('keeps the form right when a filter is taken away above the products', async () => {
  const api = standInApi()
  api.answers('get', PRODUCTS, listOf([PHONE], { totalItems: 3 }))
  const { rerender } = show('brand=samsung&maxPrice=20000&sort=country')
  await userEvent.click(box('India (11)'))
  await inForm().findByRole('button', { name: 'Show 3 results', ...hidden })

  rerender(listAt('', { list: listOf([PHONE], { totalItems: 40 }) }))

  expect(form().querySelectorAll('input:checked')).toHaveLength(0)
  expect(inForm().getByLabelText('Highest price in rupees')).toHaveProperty('value', '')
  expect(inForm().getByLabelText('Sort by')).toHaveProperty('value', '')
  expect(button('Show 40 results')).toBeTruthy()
})

it('begins another search with an empty form', async () => {
  const { rerender } = show('', { place: { search: 'phone' } })
  await userEvent.click(box('Samsung (12)'))

  rerender(listAt('', { place: { search: 'cable' } }))

  expect(form().querySelectorAll('input:checked')).toHaveLength(0)
})

it('says what leaves nothing, also when nobody offers it', () => {
  show(
    'brand=samsung&brand=nokia&country=IN&country=no country&spec=what:ever&maxPrice=10&sort=country',
    {
      list: listOf([], { filters: { ...LIST.filters } }),
    },
  )

  expect(Object.keys(links()).sort()).toEqual([
    'Take away India',
    'Take away Samsung',
    'Take away Up to ₹10',
    'Take away no country',
    'Take away nokia',
    'Take away what:ever',
  ])
  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/c/phones?sort=country',
  )
  expect(screen.getByRole('status').textContent).toBe('No products')
})

it('leads from a page that is no longer there to the first one', () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})

  expect(() => show('brand=samsung&page=9', { list: listOf([], { totalItems: 30 }) })).toThrow(
    expect.objectContaining({
      digest: expect.stringContaining(';/c/phones?brand=samsung;307') as string,
    }),
  )
})

// The price on the card is that of the blue one, so the page must not open with a cheaper black one.
it('leads to the version that somebody is looking for', () => {
  show('spec=colour:Blue%3A+dark&maxPrice=40000', { list: WITH_SPECS })

  // Several versions fit, so the card cannot add one, and leads to the one that fits best.
  const card = within(screen.getByRole('article'))
  const links = card.getAllByRole('link')
  expect(links.map((link) => link.textContent)).toEqual([
    'Galaxy A56',
    'Choose a version of Galaxy A56',
  ])
  expect(links.map((link) => link.getAttribute('href'))).toEqual([
    '/p/samsung-galaxy-a56?spec=colour%3ABlue%3A+dark',
    '/p/samsung-galaxy-a56?spec=colour%3ABlue%3A+dark',
  ])
  cleanup()

  show('')
  expect(
    within(screen.getByRole('article'))
      .getAllByRole('link')
      .map((link) => link.getAttribute('href')),
  ).toEqual(['/p/samsung-galaxy-a56', '/p/samsung-galaxy-a56'])
})

it('adds a product to the cart from its card when one version fits, and only then', () => {
  show('', { list: listOf([{ ...PHONE, slug: 'one', onlyVersion: 'v-one' }, PHONE]) })

  const [single, several] = screen.getAllByRole('article').map((card) => within(card))
  expect(single!.getByRole('button', { name: 'Add to cart Galaxy A56' })).toBeDefined()
  expect(single!.queryByRole('link', { name: /Choose a version/ })).toBeNull()
  expect(several!.queryByRole('button', { name: /Add to cart/ })).toBeNull()
  expect(several!.getByRole('link', { name: 'Choose a version of Galaxy A56' })).toBeDefined()
})

it('adds the one version with the price that the card shows, so the cart can say when it changes', async () => {
  const api = standInApi()
  api.answers('post', '/api/v1/cart/items', {
    lines: [],
    units: 1,
    subtotalPaise: 2999900,
    leftOut: 0,
  })
  show('', { list: listOf([{ ...PHONE, slug: 'one', onlyVersion: 'v-one', pricePaise: 2899900 }]) })

  await userEvent.click(screen.getByRole('button', { name: 'Add to cart Galaxy A56' }))

  await waitFor(() =>
    expect(api.sent).toEqual([{ sku: 'v-one', quantity: 1, priceSeenPaise: 2899900 }]),
  )
})

/** The rows C1 to C3 of docs/design/test/issue-396-stars-on-cards.md. */
describe('the stars of a card', () => {
  const card = () => screen.getByRole('article')
  const starsIn = (place: Element) => place.querySelectorAll('svg.lucide-star')
  const filled = (place: Element) => place.querySelectorAll('svg.fill-warning')

  // C1
  it('stand with their number under the name, and a screen reader says a whole sentence', () => {
    show('', { ratings: new Map([[PHONE.id, { count: 12, averageTenths: 43 }]]) })

    expect(starsIn(card())).toHaveLength(5)
    expect(filled(card())).toHaveLength(4)
    const short = within(card()).getByText('4.3 (12)')
    const sentence = within(card()).getByText('4.3 out of 5, from 12 reviews')
    // Each says it once: the eye reads the short one, and a screen reader the sentence.
    expect(short.getAttribute('aria-hidden')).toBe('true')
    expect(sentence.className).toBe('sr-only')
    expect(starsIn(card())[0]!.closest('[aria-hidden]')).not.toBeNull()
    const name = within(card()).getByRole('heading', { name: PHONE.name })
    const price = within(card()).getByText('₹29,999')
    expect(name.compareDocumentPosition(short) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(short.compareDocumentPosition(price) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  // C2: nothing is made up.
  it('are not there without a published review: no star, no number, no word', () => {
    show('')
    const without = card().innerHTML

    expect(starsIn(card())).toHaveLength(0)
    expect(card().textContent).not.toMatch(/review|out of 5|\(\d/)
    cleanup()

    // What belongs to another product never stands on this card.
    show('', { ratings: new Map([['another', { count: 9, averageTenths: 50 }]]) })
    expect(card().innerHTML).toBe(without)
  })

  // C3
  it('belong to their own product, one star as well as five', () => {
    const [first, second, third] = phones(3) as [typeof PHONE, typeof PHONE, typeof PHONE]
    show('', {
      list: listOf([first, second, third]),
      ratings: new Map([
        [third.id, { count: 1, averageTenths: 10 }],
        [first.id, { count: 2, averageTenths: 45 }],
      ]),
    })

    const cards = screen.getAllByRole('article')
    expect(cards.map((each) => filled(each).length)).toEqual([5, 0, 1])
    expect(cards.map((each) => /out of 5.*?reviews?/.exec(each.textContent)?.[0])).toEqual([
      'out of 5, from 2 reviews',
      undefined,
      'out of 5, from 1 review',
    ])
  })
})

it('loads at once only the picture that a shopper sees first', () => {
  show('', { list: listOf(phones(3)) })

  const loading = screen.getAllByRole('img').map((picture) => picture.getAttribute('loading'))
  expect(loading.filter((when) => when !== 'lazy')).toHaveLength(1)
})
