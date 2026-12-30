// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { EMPTY_CART } from '@/lib/cart'
import { choose } from '@/lib/chosen-to-compare'
import { forgetCart } from '@/lib/known-cart'
import { SHOP_NAME, SHOP_NAME_IN_COLOURS } from '@/lib/shop'
import type { ShownCategory } from '@/lib/shown-categories'
import { standInApi } from '@/test/api'
import { watchSizes } from '@/test/observers'
import { SELLER } from '@/test/tax-settings'
import { PAGE_BAR } from './BottomBars'
import { WhatWeSell } from './CategoryButtons'
import { ShopFrame } from './ShopFrame'

vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/',
  useSearchParams: () => new URLSearchParams(),
}))

// The band at the bottom measures itself.
beforeEach(() => void watchSizes())
afterEach(() => {
  cleanup()
  forgetCart()
  vi.unstubAllGlobals()
})

const SHELF: ShownCategory[] = [
  {
    slug: 'audio',
    name: 'Audio',
    icon: null,
    picture: null,
    products: 1,
    inside: [{ slug: 'earbuds', name: 'Earbuds', products: 1 }],
  },
  {
    slug: 'cables-chargers',
    name: 'Cables & chargers',
    icon: null,
    picture: null,
    products: 1,
    inside: [],
  },
]

function shopWith(items: ShownCategory[]) {
  const api = standInApi()
  api.answers('get', '/api/v1/auth/session', { signedIn: false, name: null })
  api.answers('get', '/api/v1/categories', { items })
  api.answers('get', '/api/v1/seller', { seller: null })
  api.answers('get', '/api/v1/news-bar', { sentence: null })
  api.answers('get', '/api/v1/cart', EMPTY_CART)
  return api
}

const open = async () => render(await ShopFrame({ children: <main>A page</main> }))

const linksIn = (place: HTMLElement) =>
  within(place)
    .getAllByRole('link', { hidden: true })
    .map((link) => [link.textContent, link.getAttribute('href')])

it('leads from the menu to every category, and to those inside it', async () => {
  shopWith(SHELF)
  await open()

  const menu = screen.getByRole('navigation', { name: 'All categories', hidden: true })
  expect(linksIn(menu)).toEqual([
    ['Audio 1 product', '/c/audio'],
    ['Earbuds 1 product', '/c/earbuds'],
    ['Cables & chargers 1 product', '/c/cables-chargers'],
  ])
  const audio = within(menu).getByText('Audio').closest('li')!
  expect(within(audio).getByText('Earbuds')).toBeTruthy()
})

const PICTURE = {
  files: [320, 640, 1280].map((width) => ({
    address: `https://media.example/audio-${width}.jpg`,
    width,
    height: width,
  })),
}

// M1 of issue 437
it('shows each category of the menu with its picture or icon and its number, and a button for what is inside', async () => {
  shopWith([
    {
      slug: 'audio',
      name: 'Audio',
      icon: 'HEADPHONES',
      picture: PICTURE,
      products: 14,
      inside: [
        { slug: 'earbuds', name: 'Earbuds', products: 6 },
        { slug: 'speakers', name: 'Speakers', products: 1 },
      ],
    },
    {
      slug: 'laptops',
      name: 'Laptops',
      icon: 'LAPTOP',
      picture: null,
      products: 1_20_000,
      inside: [],
    },
  ])
  await open()

  const menu = screen.getByRole('navigation', { name: 'All categories', hidden: true })
  const rows = [...menu.querySelectorAll(':scope > ul > li')]
  const [audio, laptops] = rows as [HTMLElement, HTMLElement]
  expect(rows).toHaveLength(2)
  // The face stands inside the link, so the whole row leads to the category.
  const audioLink = within(audio).getAllByRole('link', { hidden: true })[0]!
  expect(audioLink.querySelector('img')!.getAttribute('srcset')).toContain('audio-320.jpg 320w')
  expect(audioLink.querySelector('img')!.getAttribute('loading')).toBe('lazy')
  expect(audioLink.querySelector('svg')).toBeNull()
  expect(audioLink.textContent).toBe('Audio 14 products')
  const laptopsLink = within(laptops).getByRole('link', { hidden: true })
  // The menu draws each icon once, and each row points at its drawing.
  const pointer = laptopsLink.querySelector('svg > use')!.getAttribute('href')!
  expect(menu.querySelector(`symbol${pointer} > svg`)!.getAttribute('class')).toContain(
    'lucide-laptop',
  )
  expect(laptopsLink.textContent).toBe('Laptops 1,20,000 products')

  // The browser's own button opens what is inside, closed at first, also without our script.
  const inside = audio.querySelector('details')!
  expect(inside.open).toBe(false)
  const button = inside.querySelector(':scope > summary')!
  expect(button.getAttribute('aria-label')).toBe('Inside Audio')
  expect(inside.contains(audioLink) || audioLink.contains(button)).toBe(false)
  expect(linksIn(inside)).toEqual([
    ['Earbuds 6 products', '/c/earbuds'],
    ['Speakers 1 product', '/c/speakers'],
  ])
  // The number stands alone where the eye sees it, and a screen reader hears its word too.
  const six = within(inside).getByText('6', { exact: false })
  expect(six.firstChild!.textContent).toBe('6')
  expect(six.querySelector('.sr-only')!.textContent).toBe(' products')
  expect(laptops.querySelector('details')).toBeNull()
  // 340 pixels wide on a phone and 400 on a laptop, which a browser test measures.
  expect(document.querySelector('dialog')!.className.split(' ')).toEqual(
    expect.arrayContaining(['w-85', 'lg:w-100']),
  )
})

// H1 of issue 408
it('names the top categories in the second row of the header, and opens the menu from there too', async () => {
  shopWith(SHELF)
  await open()

  const header = within(screen.getByRole('banner'))
  expect(linksIn(header.getByRole('navigation', { name: 'Categories' }))).toEqual([
    ['Audio', '/c/audio'],
    ['Cables & chargers', '/c/cables-chargers'],
  ])
  const menu = document.querySelector('dialog')!
  const openers = header
    .getAllByRole('button', { name: /categories/i })
    .map((button) => [button.textContent, button.getAttribute('commandfor')])
  expect(openers).toEqual([
    ['', menu.id],
    ['All categories', menu.id],
  ])
  // A dialog inside something hidden does not show, whichever button opens it.
  const hiddenAt = (place: Element | null): string[] =>
    place
      ? [...place.classList]
          .filter((name) => /(^|:)hidden$/.test(name))
          .concat(hiddenAt(place.parentElement))
      : []
  expect(hiddenAt(menu)).toEqual([])
})

// H2 of issue 408
it('leads from the header to the wishlist, with its word', async () => {
  shopWith(SHELF)
  await open()

  const wishlist = within(screen.getByRole('banner')).getByRole('link', { name: 'Wishlist' })
  expect(wishlist.getAttribute('href')).toBe('/account/wishlist')
})

// One band, so that no bar can cover another one: a page's own bar above, and what is chosen to compare below.
it('shows between the page and the footer what is chosen to compare', async () => {
  shopWith(SHELF)
  await open()
  act(() => choose({ slug: 'earbuds', name: 'Earbuds' }, ['a', 'b']))

  const bar = screen.getByRole('region', { name: 'Compare' })
  const band = bar.parentElement!

  expect(band.previousElementSibling!.textContent).toBe('A page')
  expect(band.nextElementSibling).toBe(screen.getByRole('contentinfo'))
  expect([...band.children]).toEqual([document.getElementById(PAGE_BAR), bar])
  act(() => choose(null, []))
})

it('leads from the footer only to pages that exist', async () => {
  shopWith(SHELF)
  await open()

  expect(linksIn(screen.getByRole('navigation', { name: 'Footer' }))).toEqual([
    ['Audio', '/c/audio'],
    ['Cables & chargers', '/c/cables-chargers'],
    ['My account', '/account'],
    ['Your addresses', '/account/addresses'],
    ['Your wishlist', '/account/wishlist'],
  ])
})

const HOLIDAY = 'No deliveries on 26 January. Orders placed before go out on 27 January.'

// W1 of issue 438
it('shows the sentence of an admin above the header, after the link that leads past both', async () => {
  shopWith(SHELF).answers('get', '/api/v1/news-bar', { sentence: HOLIDAY })
  await open()

  const bar = screen.getByRole('region', { name: 'News' })
  expect(bar.textContent).toBe(HOLIDAY)
  expect(bar.nextElementSibling).toBe(screen.getByRole('banner'))
  expect(bar.previousElementSibling!.textContent).toBe('Skip to content')
  // The drawing says nothing of its own, and nothing in the bar can be pressed.
  expect(bar.querySelector('svg')!.getAttribute('aria-hidden')).toBe('true')
  expect(bar.querySelector('a, button, [role]')).toBeNull()
  // In every page, so it stays small: itself, a line and a drawing.
  expect(bar.querySelectorAll(':not(svg *)')).toHaveLength(2)
})

// W2 of issue 438
it('has no bar at all without a sentence', async () => {
  shopWith(SHELF)
  await open()

  expect(screen.queryByRole('region', { name: 'News' })).toBeNull()
  expect(screen.getByRole('banner').previousElementSibling!.textContent).toBe('Skip to content')
})

// W3 of issue 438: the sentence is text, whatever it looks like.
it('draws no link and no tag that somebody typed into the sentence', async () => {
  const typed = '<a href="https://example.com">Read</a> www.example.com'
  shopWith(SHELF).answers('get', '/api/v1/news-bar', { sentence: typed })
  await open()

  const bar = screen.getByRole('region', { name: 'News' })
  expect(bar.textContent).toBe(typed)
  expect(bar.querySelector('a')).toBeNull()
})

// W4 of issue 438
it('shows the page without the bar when the API has a problem, and writes it down', async () => {
  const written = vi.spyOn(console, 'error').mockImplementation(() => {})
  shopWith(SHELF).refuses('get', '/api/v1/news-bar', 'internal_error', 500)
  await open()

  expect(screen.getByRole('main').textContent).toBe('A page')
  expect(screen.queryByRole('region', { name: 'News' })).toBeNull()
  expect(screen.getByRole('navigation', { name: 'Categories' })).toBeTruthy()
  expect(written).toHaveBeenCalledWith(expect.objectContaining({ code: 'internal_error' }))
})

// The Consumer Protection (E-Commerce) Rules, 2020, rules 4(2) and 4(4) (#171).
it('says below every page who sells, and how to reach customer care and the grievance officer', async () => {
  shopWith(SHELF).answers('get', '/api/v1/seller', { seller: SELLER })
  await open()

  const seller = within(screen.getByRole('contentinfo')).getByRole('region', { name: 'Who sells' })
  const said = [...seller.querySelectorAll('h2, dt, dd')].map((part) => [
    part.tagName,
    part.textContent,
  ])
  expect(said).toEqual([
    ['H2', 'Who sells'],
    ['DT', 'Legal name'],
    ['DD', 'Sample Traders'],
    ['DT', 'Registered address'],
    ['DD', '1 Example RoadSample MarketSample Town 226001Uttar Pradesh'],
    ['DT', 'GSTIN'],
    ['DD', '09AAAAA0000A1Z0'],
    ['H2', 'Customer care'],
    ['DT', 'Email'],
    ['DD', 'care@example.com'],
    ['DT', 'Phone'],
    ['DD', '98765 43210'],
    ['H2', 'Grievance officer'],
    ['DT', 'Name'],
    ['DD', 'Asha Example'],
    ['DT', 'Designation'],
    ['DD', 'Proprietor'],
    ['DT', 'Email'],
    ['DD', 'care@example.com'],
    ['DT', 'Phone'],
    ['DD', '98765 43210'],
  ])
  expect(
    within(seller)
      .getAllByRole('link')
      .map((link) => link.getAttribute('href')),
  ).toEqual([
    'mailto:care@example.com',
    'tel:+919876543210',
    'mailto:care@example.com',
    'tel:+919876543210',
  ])
  const lines = [...seller.querySelectorAll('address > span')].map((line) => line.textContent)
  expect(lines).toEqual(['1 Example Road', 'Sample Market', 'Sample Town 226001', 'Uttar Pradesh'])
})

// W1 of issue 408: on a laptop who sells stands first, and the Tab key begins there too.
it('lets the keyboard begin the footer in who sells, before its other links', async () => {
  shopWith(SHELF).answers('get', '/api/v1/seller', { seller: SELLER })
  await open()

  const footer = screen.getByRole('contentinfo')
  const [first] = footer.querySelectorAll('a, button, input, select, textarea')
  expect(first!.closest('[aria-label="Who sells"]')).not.toBeNull()
  expect(footer.textContent).toMatch(/^.*family business.*Who sells.*What we sell.*Your account/)
})

// The owner is the officer today, at the same email and phone. Another one would have their own.
it('names the grievance officer with their own email and phone', async () => {
  const seller = {
    ...SELLER,
    grievanceOfficer: {
      name: 'Ravi Example',
      designation: 'Partner',
      email: 'grievance@example.com',
      phone: '9123456780',
    },
  }
  shopWith(SHELF).answers('get', '/api/v1/seller', { seller })
  await open()

  const region = screen.getByRole('region', { name: 'Who sells' })
  expect(
    within(region)
      .getAllByRole('link')
      .map((link) => link.getAttribute('href')),
  ).toEqual([
    'mailto:care@example.com',
    'tel:+919876543210',
    'mailto:grievance@example.com',
    'tel:+919123456780',
  ])
  expect(region.textContent).toContain(
    'Grievance officerNameRavi ExampleDesignationPartnerEmailgrievance@example.comPhone91234 56780',
  )
})

it('writes no empty line for an address without a second one', async () => {
  const seller = { ...SELLER, address: { ...SELLER.address, line2: null } }
  shopWith(SHELF).answers('get', '/api/v1/seller', { seller })
  await open()

  const lines = [...document.querySelectorAll('address > span')].map((line) => line.textContent)
  expect(lines).toEqual(['1 Example Road', 'Sample Town 226001', 'Uttar Pradesh'])
})

// Half a seller would look like the whole of one. The page of the tax settings says what is missing.
it('says nothing about the seller until all of it is typed in', async () => {
  shopWith(SHELF)
  await open()

  expect(screen.queryByRole('region', { name: 'Who sells' })).toBeNull()
  expect(screen.getByRole('contentinfo').textContent).not.toMatch(/GSTIN|Grievance|Customer care/)
  expect(linksIn(screen.getByRole('contentinfo')).map(([, href]) => href)).not.toContainEqual(
    expect.stringMatching(/^(mailto|tel):/),
  )
})

it('shows the page without the seller when the API has a problem, and writes it down', async () => {
  const written = vi.spyOn(console, 'error').mockImplementation(() => {})
  shopWith(SHELF).refuses('get', '/api/v1/seller', 'internal_error', 500)
  await open()

  expect(screen.getByRole('main').textContent).toBe('A page')
  expect(screen.queryByRole('region', { name: 'Who sells' })).toBeNull()
  expect(linksIn(screen.getByRole('navigation', { name: 'Footer' }))).toHaveLength(5)
  expect(written).toHaveBeenCalledWith(expect.objectContaining({ code: 'internal_error' }))
})

// The first version's logo named its gradients, and a hidden copy could take another's colours away (#51). The
// power p names nothing (#354), so neither copy can.
it('shows the logo above and below the page, each drawing its own colours', async () => {
  shopWith(SHELF)
  await open()

  const [start] = SHOP_NAME_IN_COLOURS
  for (const place of ['banner', 'contentinfo']) {
    expect(within(screen.getByRole(place)).getByText(start.trim())).toBeTruthy()
    const drawing = screen.getByRole(place).querySelector('svg[viewBox="0 0 64 64"]')
    expect(drawing?.querySelectorAll('rect, path, circle')).toHaveLength(4)
    expect(drawing?.querySelector('[id]')).toBeNull()
    expect(drawing?.outerHTML).not.toMatch(/url\(|href=/)
  }
  expect(screen.getByRole('link', { name: `${SHOP_NAME} home` }).getAttribute('href')).toBe('/')
  const ids = [...document.querySelectorAll('[id]')].map(({ id }) => id)
  expect(new Set(ids).size).toBe(ids.length)
})

it('leads past the header to the page itself', async () => {
  shopWith(SHELF)
  await open()

  const [first] = screen.getAllByRole<HTMLAnchorElement>('link')
  expect(first!.textContent).toBe('Skip to content')
  expect(document.querySelector(first!.getAttribute('href')!)?.textContent).toBe('A page')
})

it('has no button for a menu that would be empty', async () => {
  shopWith([])
  await open()

  expect(screen.queryByRole('button', { name: /categories/i })).toBeNull()
  expect(screen.queryByRole('navigation', { name: 'Categories' })).toBeNull()
  expect(screen.queryByText('What we sell')).toBeNull()
  expect(screen.getByRole('searchbox')).toBeTruthy()
})

it('shows the page without the menu when the API has a problem, and writes it down', async () => {
  const written = vi.spyOn(console, 'error').mockImplementation(() => {})
  shopWith(SHELF).refuses('get', '/api/v1/categories', 'internal_error', 500)
  await open()

  expect(screen.getByRole('main').textContent).toBe('A page')
  expect(screen.getByRole('searchbox')).toBeTruthy()
  expect(screen.queryByRole('button', { name: /categories/i })).toBeNull()
  expect(written).toHaveBeenCalledWith(expect.objectContaining({ code: 'internal_error' }))
})

it('asks the API as often for 20 categories as for 2', async () => {
  for (const many of [2, 20]) {
    const api = shopWith(
      Array.from({ length: many }, (_, place) => ({
        slug: `kind-${place}`,
        name: `Kind ${place}`,
        products: place + 1,
        icon: place % 2 ? 'TABLET' : null,
        picture: place % 3 ? PICTURE : null,
        inside: [{ slug: `inside-${place}`, name: `Inside ${place}`, products: 1 }],
      })),
    )
    await open()

    const menu = screen.getByRole('navigation', { name: 'All categories', hidden: true })
    expect(linksIn(menu)).toHaveLength(2 * many)
    expect(linksIn(screen.getByRole('navigation', { name: 'Categories' }))).toHaveLength(many)
    // The header asks the last two from the browser, both at once.
    await vi.waitFor(() =>
      expect([...api.calls].sort()).toEqual([
        'GET /api/v1/auth/session',
        'GET /api/v1/cart',
        'GET /api/v1/categories',
        'GET /api/v1/news-bar',
        'GET /api/v1/seller',
      ]),
    )
    cleanup()
  }
})

it('offers what we sell to somebody who found nothing, if we sell anything', () => {
  const { rerender } = render(<WhatWeSell categories={SHELF} />)
  expect(linksIn(screen.getByRole('region', { name: 'Or look at what we sell' }))).toEqual([
    ['Audio', '/c/audio'],
    ['Cables & chargers', '/c/cables-chargers'],
  ])

  rerender(<WhatWeSell categories={[]} />)
  expect(screen.queryByRole('heading')).toBeNull()
})

it('asks once for the cart of somebody who is signed in, also so that the cart from before joins it', async () => {
  const api = shopWith(SHELF)
  api.answers('get', '/api/v1/auth/session', { signedIn: true, name: 'Priya Sharma' })
  await open()

  await vi.waitFor(() => expect(api.calls).toContain('GET /api/v1/cart'))
  expect(api.calls.filter((call) => call === 'GET /api/v1/cart')).toHaveLength(1)
})
