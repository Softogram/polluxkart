// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import LoadingHistory from './loading'
import HistoryPage from './page'
import type { Entry } from './words'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/audit',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const LOG = '/api/v1/admin/audit'
const USERS = '/api/v1/admin/users'
const NAMES = '/api/v1/admin/users/names'

const ASHA = {
  id: 'asha',
  email: 'asha@example.com',
  name: 'Asha Mishra',
  role: 'ADMIN',
  status: 'ACTIVE',
  joinedAt: '2026-09-13T10:00:00Z',
} satisfies components['schemas']['AdminAccountSummary']

const RAMESH = { ...ASHA, id: 'ramesh', email: 'ramesh@example.com', name: null }

const PRICE = {
  id: 'price',
  // Already the next day in India.
  happenedAt: '2026-12-20T20:35:00Z',
  actor: 'ADMIN',
  actorId: 'asha',
  action: 'SKU_CHANGED',
  subject: 'version',
  changes: [{ field: 'PRICE_PAISE', before: '129900', after: '119900' }],
  requestId: 'request-of-asha',
} satisfies Entry

const DISABLED = {
  id: 'disabled',
  happenedAt: '2026-12-20T06:30:00Z',
  actor: 'ADMIN',
  actorId: 'former',
  action: 'USER_DISABLED',
  subject: 'priya',
  changes: [{ field: 'USER_STATUS', before: 'ACTIVE', after: 'DISABLED' }],
  requestId: null,
} satisfies Entry

function admins(...items: (typeof ASHA | typeof RAMESH)[]) {
  return { items, page: 1, size: 100, totalItems: items.length, totalPages: 1 }
}

async function show(searchParams: Record<string, string> = {}) {
  render(
    await HistoryPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(searchParams),
    }),
  )
}

const entries = () => within(screen.getByRole('main')).getAllByRole('listitem')

it('shows each entry in words: what, when, who, what changed and what it was done to', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [PRICE], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  const [price] = entries() as [HTMLElement]
  expect(within(price).getByText('Version of a product changed')).toBeTruthy()
  expect(price.textContent).toContain('2:05 am · Asha Mishra')
  expect(within(price).getByRole('term').textContent).toBe('Price')
  expect(within(price).getByRole('definition').textContent).toBe('from ₹1,299 to ₹1,199')
  expect(
    within(price).getByRole('link', { name: 'Everything done to it' }).getAttribute('href'),
  ).toBe('/admin/audit?subject=version')
  expect(price.textContent).toContain('Reference request-of-asha')
  expect(price.textContent).not.toMatch(/SKU_CHANGED|PRICE_PAISE|asha@/)
  expect(api.calls).toEqual([`GET ${LOG}`, `GET ${USERS}?role=ADMIN&size=100`])
})

// Look B of #428
it('shows one table for each day in India, with the old value, an arrow and the new one', async () => {
  const api = standInApi()
  const later = { ...PRICE, id: 'later', happenedAt: '2026-12-21T05:00:00Z' } satisfies Entry
  api.answers('get', LOG, { items: [later, PRICE, DISABLED], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))
  api.answers('get', NAMES, { items: [{ id: 'former', name: 'Vikram' }] })

  await show()

  // 20:35 in London is already the next day in India.
  expect(screen.getAllByRole('heading', { level: 2 }).map((day) => day.textContent)).toEqual([
    '21 December 2026',
    '20 December 2026',
  ])
  const first = within(screen.getByRole('table', { name: 'Changes of 21 December 2026' }))
  expect(first.getAllByRole('columnheader').map((head) => head.textContent)).toEqual([
    'Time',
    'Who',
    'What happened',
    'What changed',
    'More',
  ])
  const rows = first.getAllByRole('row').slice(1)
  expect(rows.map((row) => within(row).getAllByRole('cell')[0]!.textContent)).toEqual([
    '10:30 am',
    '2:05 am',
  ])
  const [, price] = rows as [HTMLElement, HTMLElement]
  const cells = within(price).getAllByRole('cell')
  expect(cells[1]!.textContent).toBe('Asha Mishra')
  expect(cells[2]!.textContent).toBe('Version of a product changed')
  expect(within(cells[3]!).getByRole('definition').textContent).toBe('from ₹1,299 to ₹1,199')
  expect(cells[3]!.querySelector('strong')?.textContent).toBe('₹1,199')
  expect(cells[3]!.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true')
  // More opens in place: the link to everything done to it, and the reference.
  const more = cells[4]!.querySelector('details')!
  expect(more.querySelector('summary')?.textContent).toBe(
    'More about version of a product changed at 2:05 am',
  )
  expect(more.textContent).toContain('Everything done to it')
  expect(more.textContent).toContain('Reference request-of-asha')
  const other = within(screen.getByRole('table', { name: 'Changes of 20 December 2026' }))
  const [disabled] = other.getAllByRole('row').slice(1) as [HTMLElement]
  expect(within(disabled).getByRole('link', { name: 'The account' }).getAttribute('href')).toBe(
    '/admin/users/priya',
  )
  // No reference, but the link to everything done to the account.
  expect(disabled.querySelector('details')?.textContent).not.toContain('Reference')
  expect(screen.getAllByRole('list', { name: /^Changes of / })).toHaveLength(2)
})

it('names the day of today as today', async () => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-12-21T12:00:00Z'))
  try {
    const api = standInApi()
    api.answers('get', LOG, { items: [PRICE], nextCursor: null })
    api.answers('get', USERS, admins(ASHA))

    await show()

    expect(screen.getByRole('heading', { level: 2 }).textContent).toBe('Today, 21 December 2026')
    expect(screen.getByRole('table', { name: 'Changes of 21 December 2026' })).toBeTruthy()
  } finally {
    vi.useRealTimers()
  }
})

it('says that nothing changed, and keeps More out of a row that has nothing more', async () => {
  const api = standInApi()
  const blocked = {
    ...DISABLED,
    actor: 'STRANGER',
    actorId: null,
    action: 'USER_SIGN_IN_BLOCKED',
    subject: null,
    changes: [],
  } satisfies Entry
  api.answers('get', LOG, { items: [blocked], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  const [row] = within(screen.getByRole('table')).getAllByRole('row').slice(1) as [HTMLElement]
  const cells = within(row).getAllByRole('cell')
  expect(cells[1]!.textContent).toBe('Somebody who was not signed in')
  expect(cells[3]!.textContent).toBe('Nothing')
  expect(cells[4]!.textContent).toBe('')
})

it('asks for the names of admins who are no longer admins, in one call, and of nobody else', async () => {
  const api = standInApi()
  const shopper = { ...DISABLED, id: 'own', actor: 'CUSTOMER', actorId: 'priya' } satisfies Entry
  const again = { ...DISABLED, id: 'again' } satisfies Entry
  api.answers('get', LOG, { items: [PRICE, DISABLED, again, shopper], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))
  api.answers('get', NAMES, { items: [{ id: 'former', name: 'Vikram' }] })

  await show()

  const [, disabled, , own] = entries() as [HTMLElement, HTMLElement, HTMLElement, HTMLElement]
  expect(disabled.textContent).toContain('Vikram')
  expect(own.textContent).toContain('A shopper')
  expect(within(disabled).getByRole('link', { name: 'The account' }).getAttribute('href')).toBe(
    '/admin/users/priya',
  )
  expect(api.calls).toEqual([
    `GET ${LOG}`,
    `GET ${USERS}?role=ADMIN&size=100`,
    `GET ${NAMES}?id=former`,
  ])
})

it('asks for what the address says, and keeps it in the fields', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [PRICE], nextCursor: null })
  api.answers('get', USERS, admins(ASHA, RAMESH))

  await show({ action: 'SKU_CHANGED', actor: 'asha', from: '2026-12-01', to: '2026-12-21' })

  expect(api.calls[0]).toBe(
    `GET ${LOG}?action=SKU_CHANGED&actor=asha&from=2026-12-01&to=2026-12-21`,
  )
  const search = screen.getByRole('search')
  expect(within(search).getByLabelText<HTMLSelectElement>('What happened').value).toBe(
    'SKU_CHANGED',
  )
  const who = within(search).getByLabelText<HTMLSelectElement>('Who')
  expect(who.value).toBe('asha')
  expect([...who.options].map(({ text }) => text)).toEqual([
    'Anybody',
    'Asha Mishra',
    'ramesh@example.com',
  ])
  expect(within(search).getByLabelText<HTMLInputElement>('From').value).toBe('2026-12-01')
  expect(within(search).getByLabelText<HTMLInputElement>('Until').value).toBe('2026-12-21')
})

it('groups the actions to choose from by where they happen in the shop', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [PRICE], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  const groups = within(screen.getByLabelText('What happened')).getAllByRole('group')
  expect(groups.map((group) => group.getAttribute('label'))).toEqual([
    'Accounts',
    'Catalog',
    'Stock',
    'Delivery',
    'Shipping',
    'Orders',
    'Coupons',
    'Invoices',
    'Reviews',
  ])
  expect(
    within(groups[2]!)
      .getAllByRole('option')
      .map(({ textContent }) => textContent),
  ).toEqual(['Stock received', 'Stock adjusted', 'Low stock limit changed'])
  expect(
    within(groups[5]!)
      .getAllByRole('option')
      .map(({ textContent }) => textContent),
  ).toEqual([
    'Order moved to another status',
    'Cash of an order recorded',
    'Cash of a returned order paid back',
    'Tracking number of an order corrected',
  ])
})

it('lists the admins by name, and keeps somebody who is no longer one at the end', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [DISABLED], nextCursor: null })
  api.answers('get', USERS, admins(RAMESH, ASHA))
  api.answers('get', NAMES, { items: [{ id: 'former', name: 'Vikram' }] })

  await show({ actor: 'former' })

  const who = screen.getByLabelText<HTMLSelectElement>('Who')
  expect([...who.options].map(({ text }) => text)).toEqual([
    'Anybody',
    'Asha Mishra',
    'ramesh@example.com',
    'Vikram',
  ])
  expect(who.value).toBe('former')
  expect(who.selectedOptions[0]?.text).toBe('Vikram')
})

it('shows only what was done to one thing, keeps that for the next search, and leads back', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [DISABLED], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))
  api.answers('get', NAMES, { items: [] })

  await show({ subject: 'priya', action: 'USER_DISABLED' })

  expect(api.calls[0]).toBe(`GET ${LOG}?action=USER_DISABLED&subject=priya`)
  expect(screen.getByText(/Only what was done to one thing/)).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Show everything' }).getAttribute('href')).toBe(
    '/admin/audit?action=USER_DISABLED',
  )
  const kept = screen.getByRole('search').querySelector<HTMLInputElement>('input[name=subject]')
  expect(kept?.type).toBe('hidden')
  expect(kept?.value).toBe('priya')
  expect(screen.queryByRole('link', { name: 'Everything done to it' })).toBeNull()
})

it('goes back page by page with the filters, and leads to the newest again', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [PRICE], nextCursor: 'price' })
  api.answers('get', USERS, admins(ASHA))

  await show({ action: 'SKU_CHANGED', older: 'before' })

  expect(api.calls[0]).toBe(`GET ${LOG}?action=SKU_CHANGED&cursor=before`)
  expect(screen.getByText('Earlier entries, the newest of them first')).toBeTruthy()
  const pages = screen.getByRole('navigation', { name: 'Pages of the history' })
  expect(within(pages).getByRole('link', { name: 'Older entries' }).getAttribute('href')).toBe(
    '/admin/audit?action=SKU_CHANGED&older=price',
  )
  expect(within(pages).getByRole('link', { name: 'Newest entries' }).getAttribute('href')).toBe(
    '/admin/audit?action=SKU_CHANGED',
  )
})

it('has no link to newer or older entries on the only page', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [PRICE], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  expect(screen.getByText('The newest first')).toBeTruthy()
  const pages = screen.getByRole('navigation', { name: 'Pages of the history' })
  expect(within(pages).queryAllByRole('link')).toHaveLength(0)
})

it('opens a long value on demand, the old above the new', async () => {
  const api = standInApi()
  const long =
    'A phone for the whole family, with a battery that lasts two days and a large screen. '
  const described = {
    ...PRICE,
    action: 'PRODUCT_CHANGED',
    changes: [{ field: 'DESCRIPTION', before: long, after: `${long}Now in blue.` }],
  } satisfies Entry
  api.answers('get', LOG, { items: [described], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  const details = within(within(screen.getByRole('table')).getByRole('definition')).getByRole(
    'group',
  )
  expect(details.tagName).toBe('DETAILS')
  expect(details.textContent).toContain(`Before: ${long}`)
  expect(details.textContent).toContain(`After: ${long}Now in blue.`)
})

it('opens what was added alone, without a before', async () => {
  const api = standInApi()
  const long =
    'A phone for the whole family, with a battery that lasts two days and a large screen. '
  const added = {
    ...PRICE,
    action: 'PRODUCT_ADDED',
    changes: [{ field: 'DESCRIPTION', before: null, after: long }],
  } satisfies Entry
  api.answers('get', LOG, { items: [added], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  const details = within(within(screen.getByRole('table')).getByRole('definition')).getByRole(
    'group',
  )
  expect(details.textContent).toBe(`Show it${long}`)
})

it('names the filters that leave nothing, and takes away one at a time', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show({ action: 'USER_DISABLED', actor: 'asha', from: '2026-12-01', to: '2026-12-02' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  const links = Object.fromEntries(
    screen
      .getAllByRole('link', { name: /^Take away/ })
      .map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
  expect(links).toEqual({
    'Take away Account disabled': '/admin/audit?actor=asha&from=2026-12-01&to=2026-12-02',
    'Take away Asha Mishra': '/admin/audit?action=USER_DISABLED&from=2026-12-01&to=2026-12-02',
    'Take away From 1 December 2026': '/admin/audit?action=USER_DISABLED&actor=asha&to=2026-12-02',
    'Take away Until 2 December 2026':
      '/admin/audit?action=USER_DISABLED&actor=asha&from=2026-12-01',
  })
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/admin/audit',
  )
})

it('says when nothing is written down yet, which is not the same as no match', async () => {
  const api = standInApi()
  api.answers('get', LOG, { items: [], nextCursor: null })
  api.answers('get', USERS, admins(ASHA))

  await show()

  expect(screen.getByRole('heading', { name: 'Nothing written down yet' })).toBeTruthy()
  expect(screen.queryByRole('search')).toBeNull()
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', LOG, 'service_unavailable', 503)
  api.answers('get', USERS, admins(ASHA))

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('list')).toBeNull()
})

/** Only a typed address holds such a filter: the form sends none. */
it('finds no page for a filter that the API refuses', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', LOG, 'validation_failed', 400)
  api.answers('get', USERS, admins(ASHA))

  await expect(show({ from: 'yesterday' })).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

it('shows boxes in the place of the history while it loads', () => {
  render(<LoadingHistory />)

  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the history')
})
