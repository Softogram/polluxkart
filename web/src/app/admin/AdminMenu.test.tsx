// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { asTheServerSendsIt } from '@/test/server'
import { AdminFrame } from './AdminFrame'
import { AdminMenu } from './AdminMenu'
import { AREAS, GROUPS, placeOf } from './areas'
import AdminLayout from './layout'
import { Bag, BagToPack, OrdersRow, OrdersToPack, ReviewsRow, ReviewsToCheck } from './MenuCounts'
import type { OrderSummary } from './numbers'

const where = vi.hoisted(() => ({ address: '/admin' }))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', () => ({ usePathname: () => where.address }))

beforeEach(() => {
  where.address = '/admin'
})
afterEach(cleanup)

const COUNTS = {
  orders: <OrdersRow count={3} />,
  bag: <Bag count={3} />,
  reviews: <ReviewsRow count={2} />,
}

/** The frame at this address, with its menu in sight, as it always is on a laptop. */
const show = (address: string) => {
  where.address = address
  render(
    <AdminMenu email="priya@example.com" counts={COUNTS}>
      <main>The page</main>
    </AdminMenu>,
  )
  document.querySelector('dialog')!.open = true
}

const menu = () => within(screen.getByRole('navigation', { name: 'Admin' }))

// F1 of docs/design/test/issue-424-admin-orders-look.md
it('names every area in four groups, in the order of the pick, each leading to its page', () => {
  show('/admin')

  const groups = menu()
    .getAllByRole('heading', { level: 3 })
    .map((heading) => [
      heading.textContent,
      within(heading.nextElementSibling as HTMLElement)
        .getAllByRole('link')
        .map((link) => link.getAttribute('href')),
    ])
  expect(groups).toEqual([
    [
      'Every day',
      ['/admin', '/admin/orders', '/admin/invoices', '/admin/reviews', '/admin/low-stock'],
    ],
    ['What you sell', ['/admin/products', '/admin/categories', '/admin/brands']],
    [
      'Delivery and payment',
      [
        '/admin/delivery-areas',
        '/admin/delivery-fee',
        '/admin/cash-on-delivery',
        '/admin/couriers',
        '/admin/coupons',
      ],
    ],
    ['The shop', ['/admin/news-bar', '/admin/tax-settings', '/admin/users', '/admin/audit']],
  ])
  expect(menu().getByRole('link', { name: 'History of changes' }).getAttribute('href')).toBe(
    '/admin/audit',
  )
  expect(menu().getByRole('link', { name: 'Accounts' }).getAttribute('href')).toBe('/admin/users')
})

// F1
it('has every area in exactly one group, and every page of admin in one area', () => {
  const hrefs = GROUPS.flatMap(({ areas }) => areas.map(({ href }) => href))
  expect(new Set(hrefs).size).toBe(hrefs.length)
  expect(AREAS.map(({ href }) => href)).toEqual(hrefs)
  const pages = Object.keys(import.meta.glob('./**/page.tsx')).map(
    (file) =>
      `/admin${file
        .replace(/^\.\//, '/')
        .replace(/\/?page\.tsx$/, '')
        .replace(/\/\([^)]+\)/g, '')}`.replace(/\/$/, '') || '/admin',
  )
  expect(pages.length).toBeGreaterThan(30)
  for (const page of pages) {
    expect(
      AREAS.filter((area) => placeOf(area, page) !== null).map(({ name }) => name),
      page,
    ).toHaveLength(1)
  }
})

// F2
it.each([
  ['/admin', 'Start', 'page'],
  ['/admin/orders', 'Orders, 3 to pack', 'page'],
  ['/admin/orders/PK2612-00042', 'Orders, 3 to pack', 'true'],
  ['/admin/invoices/gstr-1', 'Invoices', 'true'],
  ['/admin/products/1/versions/new', 'Products', 'true'],
])('marks the open area on %s', (address, name, current) => {
  show(address)

  const open = menu()
    .getAllByRole('link')
    .filter((link) => link.hasAttribute('aria-current'))
  expect(open.map((link) => [link.textContent, link.getAttribute('aria-current')])).toEqual([
    [name.replace(', 3 to pack', ' 3'), current],
  ])
  expect(open[0]!.className).toContain('bg-background')
  expect(open[0]!.className).toContain('font-semibold')
  expect(menu().getByRole('link', { name })).toBe(open[0])
})

// F3
it('shows the orders to pack and the reviews to check, and no number for low stock', () => {
  show('/admin')

  expect(menu().getByRole('link', { name: 'Orders, 3 to pack' })).toBeTruthy()
  expect(menu().getByRole('link', { name: 'Reviews, 2 to check' })).toBeTruthy()
  expect(menu().getByRole('link', { name: 'Low stock' }).textContent).toBe('Low stock')
  // On a phone the bag leads to the orders to pack.
  const links = screen.getAllByRole('link', { name: 'Orders, 3 to pack' })
  expect(links.map((link) => link.getAttribute('href'))).toEqual([
    '/admin/orders',
    '/admin/orders?sort=OLDEST&status=CONFIRMED',
  ])
})

// F3: what axe's rule label-content-name-mismatch asks, for those who press a link by saying what it shows.
it('names each link of the frame with the words that it shows, in their order', () => {
  show('/admin/orders')

  const links = screen.getAllByRole('link', { hidden: true })
  expect(links.length).toBeGreaterThan(20)
  for (const link of links) {
    const shown = wordsOf(link.textContent)
    const name = wordsOf(link.getAttribute('aria-label') ?? link.textContent)
    expect(` ${name} `, link.getAttribute('href')!).toContain(` ${shown} `)
  }
})

/** The words of a text, as axe splits them: anything but letters and numbers ends a word. */
const wordsOf = (text: string) =>
  text
    .toLowerCase()
    .split(/[^\p{L}\p{N}]+/u)
    .filter(Boolean)
    .join(' ')

// F4
it('says who is signed in, leads to the shop, and opens on a phone with a button', () => {
  show('/admin/orders')

  expect(screen.getByText('Signed in as priya@example.com')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'To the shop' }).getAttribute('href')).toBe('/')
  expect(screen.getByRole('button', { name: 'Admin menu' })).toBeTruthy()
  const panel = screen.getByRole('dialog', { name: 'Admin menu' })
  expect(panel.className).toContain('bg-secondary')
  expect(panel.className).toContain('lg:not-open:static')
  expect(screen.getByRole('heading', { name: 'Admin menu' }).parentElement!.className).toContain(
    'lg:group-not-open/panel:sr-only',
  )
  expect(screen.getByRole('main').textContent).toBe('The page')
  // The logo leads to the start page, on the phone's bar and at the top of the menu.
  expect(
    screen.getAllByRole('link', { name: /admin, start$/ }).map((link) => link.getAttribute('href')),
  ).toEqual(['/admin', '/admin'])
})

const SUMMARY = (orders: number): OrderSummary => ({
  toPack: { orders, inCash: 0, cashToCollectPaise: 0 },
  packed: { orders: 0 },
  cashToCome: { orders: 0, totalPaise: 0 },
  placedToday: { from: '2026-12-23', to: '2026-12-23', orders: 0, totalPaise: 0, byStatus: [] },
  placedInSevenDays: {
    from: '2026-12-17',
    to: '2026-12-23',
    orders: 0,
    totalPaise: 0,
    byStatus: [],
  },
})

// F3
it.each([
  [12345, ', 12,345 to pack'],
  [0, ''],
])('counts %i orders to pack for the pill', async (orders, words) => {
  standInApi().answers('get', '/api/v1/admin/orders/summary', SUMMARY(orders))

  render(
    <>
      {await OrdersToPack()}
      {await BagToPack()}
    </>,
  )

  // The number in the pill, and the name of each link says it too.
  const [row, bag] = screen.getAllByRole('link')
  expect([row!.textContent, bag!.textContent]).toEqual(
    orders === 0 ? ['Orders', ''] : ['Orders 12,345', ' 12,345'],
  )
  expect(screen.getAllByRole('link', { name: `Orders${words}` })).toEqual([row, bag])
  expect(bag!.getAttribute('href')).toBe('/admin/orders?sort=OLDEST&status=CONFIRMED')
})

// F5
it('shows no pill when a number could not come, and the frame stays', async () => {
  const api = standInApi()
  api.refuses('get', '/api/v1/admin/orders/summary', 'service_unavailable', 503)
  api.refuses('get', '/api/v1/admin/reviews', 'service_unavailable', 503)

  render(
    <>
      {await OrdersToPack()}
      {await BagToPack()}
      {await ReviewsToCheck()}
    </>,
  )

  expect(screen.getAllByRole('link').map((link) => [link.textContent, link.ariaLabel])).toEqual([
    ['Orders', null],
    ['', 'Orders'],
    ['Reviews', null],
  ])
})

// F3
it('counts the reviews that wait with one call', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/admin/reviews', {
    items: [],
    page: 1,
    size: 1,
    totalItems: 4,
    totalPages: 4,
  })

  render(<>{await ReviewsToCheck()}</>)

  expect(screen.getByRole('link', { name: 'Reviews, 4 to check' }).textContent).toBe('Reviews 4')
  expect(api.calls).toEqual(['GET /api/v1/admin/reviews?status=PENDING&size=1'])
})

// F6
it.each([
  [
    'a shopper',
    (api: ReturnType<typeof standInApi>) =>
      api.answers('get', '/api/v1/me', {
        email: 'a@example.com',
        role: 'CUSTOMER',
        hasPassword: true,
      }),
  ],
  [
    'nobody',
    (api: ReturnType<typeof standInApi>) =>
      api.refuses('get', '/api/v1/me', 'unauthenticated', 401),
  ],
  [
    'an admin without the code',
    (api: ReturnType<typeof standInApi>) => api.refuses('get', '/api/v1/me', 'totp_required', 403),
  ],
])('shows no frame to %s, and asks for no number', async (_, who) => {
  const api = standInApi()
  who(api)

  render(await asTheServerSendsIt(await AdminLayout({ children: <main>The page</main> })))

  expect(screen.queryByRole('navigation')).toBeNull()
  expect(screen.getByRole('main').textContent).toBe('The page')
  expect(api.calls).toEqual(['GET /api/v1/me'])
})

// F6
it('stands around the page of an admin', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', {
    email: 'priya@example.com',
    role: 'ADMIN',
    hasPassword: true,
  })
  api.answers('get', '/api/v1/admin/orders/summary', SUMMARY(3))
  api.answers('get', '/api/v1/admin/reviews', {
    items: [],
    page: 1,
    size: 1,
    totalItems: 2,
    totalPages: 2,
  })

  const frame = await AdminLayout({ children: <main>The page</main> })

  expect(frame).toMatchObject({ type: AdminMenu, props: { email: 'priya@example.com' } })
  // Each number comes on its own: the orders to pack in the menu and on the phone's bag, and the reviews to check.
  const { counts } = (
    frame as { props: { counts: Record<'orders' | 'bag' | 'reviews', ReactNode> } }
  ).props
  render(
    await asTheServerSendsIt(
      <>
        <nav aria-label="Menu">{counts.orders}</nav>
        <nav aria-label="Bar">{counts.bag}</nav>
        <nav aria-label="Reviews">{counts.reviews}</nav>
      </>,
    ),
  )
  const link = (place: string, name: string) =>
    within(screen.getByRole('navigation', { name: place }))
      .getByRole('link', { name })
      .getAttribute('href')
  expect(link('Menu', 'Orders, 3 to pack')).toBe('/admin/orders')
  expect(link('Bar', 'Orders, 3 to pack')).toBe('/admin/orders?sort=OLDEST&status=CONFIRMED')
  expect(link('Reviews', 'Reviews, 2 to check')).toBe('/admin/reviews')
})

// W8 of docs/design/test/issue-454-packing-slip.md: a page that an admin prints, such as a packing slip, goes on paper
// without the menu, its bar on a phone or the room that the frame keeps at its sides.
it('stays off paper, with the room at the sides of the page', () => {
  show('/admin/orders/PK2612-00042/packing-slip')

  const header = screen.getByRole('navigation', { name: 'Admin' }).closest('header')!
  expect(header.className).toContain('print:hidden')
  expect(header.contains(screen.getByText('The page'))).toBe(false)
  cleanup()
  render(<AdminFrame>The page</AdminFrame>)
  expect(screen.getByRole('main').className).toContain('print:max-w-none print:p-0')
})
