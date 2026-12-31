// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import LoadingInvoices from './loading'
import InvoicesPage, { type ListedInvoice } from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/invoices',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const INVOICES = '/api/v1/admin/invoices'

const NEWEST = {
  number: 'PK/27-28/000001',
  // Still 31 March in London, and the first hour of the new financial year in India.
  issuedAt: '2027-03-31T18:45:00Z',
  orderNumber: 'PK2703-00042',
  placeOfSupply: 'JAMMU_AND_KASHMIR',
  totalPaise: 11_800_000,
  gstPaise: 1_800_000,
  creditNote: null,
} satisfies ListedInvoice

const BEFORE = {
  number: 'PK/26-27/000123',
  issuedAt: '2027-03-31T09:30:00Z',
  orderNumber: 'PK2703-00041',
  placeOfSupply: 'UTTAR_PRADESH',
  totalPaise: 99_900,
  gstPaise: 15_239,
  creditNote: null,
} satisfies ListedInvoice

function listOf(
  items: ListedInvoice[],
  { page = 1, totalItems = items.length, totalPages = 1 } = {},
) {
  return { items, page, size: 50, totalItems, totalPages }
}

/** The cards that a phone shows in the place of the table. */
const cards = () => within(screen.getByRole('list', { name: 'Invoices, the newest first' }))
const table = () => within(screen.getByRole('table', { name: 'Invoices, the newest first' }))

async function show(searchParams: Record<string, string> = {}) {
  render(
    await InvoicesPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(searchParams),
    }),
  )
}

const linkToTheExport = () =>
  screen.getByRole('link', { name: 'Numbers for your accountant' }).getAttribute('href')

// W1, and V1 of docs/design/test/issue-424-admin-orders-look.md
it('lists each invoice with its day in India, its order, its state and its GST', async () => {
  const api = standInApi()
  api.answers('get', INVOICES, listOf([NEWEST, BEFORE]))

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Invoices')
  expect(screen.getByText('2 invoices, the newest first')).toBeTruthy()
  expect(linkToTheExport()).toBe('/admin/invoices/gstr-1')
  expect(screen.getByText('A month or a quarter, in one file, for GSTR-1.')).toBeTruthy()
  // On a laptop, a table.
  expect(screen.getByRole('table').className).toMatch(/^hidden .*lg:table$/)
  expect(
    table()
      .getAllByRole('columnheader')
      .map((cell) => cell.textContent),
  ).toEqual(['Invoice', 'Issued', 'Order', 'Place of supply', 'Total', 'GST', 'PDF'])
  const [, newest, before] = table().getAllByRole('row') as [HTMLElement, HTMLElement, HTMLElement]
  expect(
    within(newest)
      .getAllByRole('cell')
      .map((cell) => cell.textContent),
  ).toEqual([
    'PK/27-28/000001',
    '1 April 2027 at 12:15 am',
    'Order PK2703-00042',
    'Jammu and Kashmir',
    '₹1,18,000',
    '₹18,000',
    'Download invoice',
  ])
  expect(
    within(newest).getByRole('link', { name: 'Order PK2703-00042' }).getAttribute('href'),
  ).toBe('/admin/orders/PK2703-00042')
  // B6 of docs/design/test/issue-156-invoice-pdf-download.md
  expect(
    within(newest).getByRole('button', { name: 'Download invoice PK/27-28/000001' }),
  ).toBeTruthy()
  expect(
    within(before).getByRole('button', { name: 'Download invoice PK/26-27/000123' }),
  ).toBeTruthy()
  expect(before.textContent).toContain('31 March 2027 at 3:00 pm')
  expect(before.textContent).toContain('₹152.39')
  // On a phone, a card for each, with the same button.
  expect(screen.getByRole('list', { name: 'Invoices, the newest first' }).className).toContain(
    'lg:hidden',
  )
  const [first] = cards().getAllByRole('listitem')
  expect(first!.textContent).toBe(
    'PK/27-28/000001₹1,18,0001 April 2027 at 12:15 am · to Jammu and Kashmir · GST ₹18,000Order PK2703-00042Download invoice',
  )
  expect(
    within(first!).getByRole('button', { name: 'Download invoice PK/27-28/000001' }),
  ).toBeTruthy()
  expect(api.calls).toEqual([`GET ${INVOICES}?page=1`])
})

// W1 of docs/design/test/issue-157-credit-notes.md
it('says which credit note took an invoice back, on which day in India, and why', async () => {
  const sentBack = {
    ...BEFORE,
    creditNote: {
      number: 'CN/27-28/000001',
      // Still 31 March in London.
      issuedAt: '2027-03-31T18:45:00Z',
      reason: 'SENT_BACK',
      late: false,
    },
  } satisfies ListedInvoice
  const returnedLate = {
    ...BEFORE,
    number: 'PK/25-26/000007',
    creditNote: {
      number: 'CN/26-27/000012',
      issuedAt: '2026-12-01T09:30:00Z',
      reason: 'RETURNED',
      late: true,
    },
  } satisfies ListedInvoice
  standInApi().answers('get', INVOICES, listOf([NEWEST, sentBack, returnedLate]))

  await show()

  // Each credit note in a row of its own, under its invoice.
  const rows = table().getAllByRole('row')
  const [, stands, , first, , second] = rows.map((row) => row.textContent)
  expect(stands).not.toMatch(/credit note|accountant/)
  expect(first).toMatch(/^Taken back/)
  expect(first).toContain(
    'Taken back by credit note CN/27-28/000001 on 1 April 2027, because the parcel came back.',
  )
  expect(first).not.toContain('accountant')
  expect(second).toContain(
    'Taken back by credit note CN/26-27/000012 on 1 December 2026, because the shopper returned the order.',
  )
  expect(second).toContain('This was after 30 November')
  expect(second).toContain('ask your accountant')
  // An invoice that was taken back stays, and so does its PDF.
  expect(table().getAllByRole('button', { name: /^Download invoice/ })).toHaveLength(3)
  // B5 of docs/design/test/issue-388-credit-note-pdf.md
  expect(
    table()
      .getAllByRole('button', { name: /^Download credit note/ })
      .map((button) => [button.getAttribute('aria-label'), button.closest('tr')]),
  ).toEqual([
    ['Download credit note CN/27-28/000001', rows[3]],
    ['Download credit note CN/26-27/000012', rows[5]],
  ])
  // A phone shows the same, card by card.
  const [, phoneFirst] = cards().getAllByRole('listitem')
  expect(phoneFirst!.textContent).toContain(
    'Taken backTaken back by credit note CN/27-28/000001 on 1 April 2027, because the parcel came back.',
  )
  expect(cards().getAllByRole('button', { name: /^Download credit note/ })).toHaveLength(2)
})

// B1 of docs/design/test/issue-434-delivery-challan.md
it('says which delivery challan sent the goods of an invoice again, on which day in India', async () => {
  const sentAgain = {
    ...BEFORE,
    challan: {
      number: 'DC/27-28/000001',
      // Still 31 March in London.
      issuedAt: '2027-03-31T18:45:00Z',
    },
  } satisfies ListedInvoice
  standInApi().answers('get', INVOICES, listOf([NEWEST, sentAgain]))

  await show()

  const [, stands, invoice, replaced] = table().getAllByRole('row') as [
    HTMLElement,
    HTMLElement,
    HTMLElement,
    HTMLElement,
  ]
  expect(stands.textContent).not.toMatch(/challan|sent again/i)
  expect(replaced.textContent).toMatch(/^Sent again/)
  expect(replaced.textContent).toContain(
    'Goods sent again free of charge with delivery challan DC/27-28/000001 on 1 April 2027.',
  )
  expect(replaced.textContent).not.toMatch(/credit note|refund/i)
  // The invoice stays, and so does its PDF.
  expect(
    within(invoice).getByRole('button', { name: 'Download invoice PK/26-27/000123' }),
  ).toBeTruthy()
  expect(
    table()
      .getAllByRole('button', { name: /^Download delivery challan/ })
      .map((button) => [button.getAttribute('aria-label'), button.closest('tr')]),
  ).toEqual([['Download delivery challan DC/27-28/000001', replaced]])
})

// W2
it('asks for what the address says, and keeps it in the fields', async () => {
  const api = standInApi()
  api.answers('get', INVOICES, listOf([BEFORE], { page: 2, totalItems: 1051, totalPages: 22 }))

  await show({
    number: '26-27/0001',
    from: '2027-03-01',
    to: '2027-03-31',
    page: '2',
    utm_source: 'x',
  })

  expect(api.calls).toEqual([
    `GET ${INVOICES}?number=26-27%2F0001&from=2027-03-01&to=2027-03-31&page=2`,
  ])
  const search = within(screen.getByRole('search'))
  expect(
    search.getByLabelText<HTMLInputElement>('Invoice, credit note or challan number').value,
  ).toBe('26-27/0001')
  expect(search.getByLabelText<HTMLInputElement>('From').value).toBe('2027-03-01')
  expect(search.getByLabelText<HTMLInputElement>('Until').value).toBe('2027-03-31')
  expect(screen.getByText('1,051 invoices, the newest first')).toBeTruthy()
  // On a phone, the days stand behind a button that says how many are chosen.
  expect(search.getByRole('button', { name: 'Days (2)' })).toBeTruthy()
  const panel = screen.getByRole('search').querySelector('dialog')!
  expect(panel.contains(search.getByLabelText('From'))).toBe(true)
  expect(panel.contains(search.getByLabelText('Invoice, credit note or challan number'))).toBe(
    false,
  )
  expect(
    within(panel)
      .getAllByRole('button', { hidden: true })
      .map((button) => button.getAttribute('aria-label') ?? button.textContent),
  ).toEqual(['Close', 'Search', 'Show the invoices'])
  const kept = 'from=2027-03-01&number=26-27%2F0001&to=2027-03-31'
  expect(screen.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    `/admin/invoices?${kept}`,
  )
  expect(screen.getByRole('link', { name: 'Next page' }).getAttribute('href')).toBe(
    `/admin/invoices?${kept}&page=3`,
  )
})

// W3
it('names the filters that leave nothing, and takes away one at a time', async () => {
  standInApi().answers('get', INVOICES, listOf([]))

  await show({ number: '999', from: '2026-12-01', to: '2026-12-31', page: '9' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  const links = Object.fromEntries(
    screen
      .getAllByRole('link', { name: /^Take away/ })
      .map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
  expect(links).toEqual({
    'Take away Number with 999': '/admin/invoices?from=2026-12-01&to=2026-12-31',
    'Take away From 1 December 2026': '/admin/invoices?number=999&to=2026-12-31',
    'Take away Until 31 December 2026': '/admin/invoices?from=2026-12-01&number=999',
    'Take away Page 9': '/admin/invoices?from=2026-12-01&number=999&to=2026-12-31',
  })
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/admin/invoices',
  )
  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.queryByRole('list', { name: 'Invoices, the newest first' })).toBeNull()
})

// W4
it('says when there is no invoice at all, and what makes one', async () => {
  standInApi().answers('get', INVOICES, listOf([]))

  await show()

  expect(screen.getByRole('heading', { name: 'No invoice yet' })).toBeTruthy()
  expect(screen.getByText(/gets its GST invoice when it is shipped/)).toBeTruthy()
  expect(screen.getByRole('link', { name: 'To the orders' }).getAttribute('href')).toBe(
    '/admin/orders',
  )
  // A return is filed for a month without sales too (#158).
  expect(linkToTheExport()).toBe('/admin/invoices/gstr-1')
  expect(screen.queryByRole('search')).toBeNull()
})

it('counts one invoice in words', async () => {
  standInApi().answers('get', INVOICES, listOf([BEFORE]))

  await show()

  expect(screen.getByText('One invoice, the newest first')).toBeTruthy()
  expect(screen.queryByRole('navigation', { name: 'Pages' })).toBeNull()
})

// W5
it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', INVOICES, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})

it('is not found for a filter that the API refuses', async () => {
  standInApi().refuses('get', INVOICES, 'validation_failed', 400)

  await expect(show({ from: 'yesterday' })).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

// W6
it('shows boxes in the place of the list while it loads', () => {
  render(<LoadingInvoices />)

  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the invoices')
})
