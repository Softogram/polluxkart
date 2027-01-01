// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import type { AccountSummary } from '../words'
import LoadingAccounts from './loading'
import AccountsPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/users',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const USERS = '/api/v1/admin/users'

const PRIYA = {
  id: 'priya',
  email: 'priya.sharma@example.com',
  name: 'Priya Sharma',
  role: 'CUSTOMER',
  status: 'DISABLED',
  // Already the next day in India.
  joinedAt: '2026-12-19T20:35:00Z',
} satisfies AccountSummary

const RAMESH = {
  id: 'ramesh',
  email: 'ramesh@example.com',
  name: null,
  role: 'ADMIN',
  status: 'ACTIVE',
  joinedAt: '2026-09-13T10:00:00Z',
} satisfies AccountSummary

function listOf(
  items: AccountSummary[],
  { page = 1, totalItems = items.length, totalPages = 1 } = {},
) {
  return { items, page, size: 50, totalItems, totalPages }
}

async function show(searchParams: Record<string, string> = {}) {
  render(
    await AccountsPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(searchParams),
    }),
  )
}

it('lists each account with what an admin needs to tell them apart', async () => {
  const api = standInApi()
  api.answers('get', USERS, listOf([PRIYA, RAMESH]))

  await show()

  expect(screen.getByText('2 accounts, the newest first')).toBeTruthy()
  // Look B of #428: a table on a laptop, and the same accounts as cards on a phone.
  const table = within(screen.getByRole('table'))
  expect(table.getAllByRole('columnheader').map((head) => head.textContent)).toEqual([
    'Account',
    'Kind',
    'State',
    'Joined',
  ])
  expect(
    table
      .getAllByRole('row')
      .slice(1)
      .map((row) =>
        within(row)
          .getAllByRole('cell')
          .map((cell) => cell.textContent),
      ),
  ).toEqual([
    [`${PRIYA.email}Priya Sharma`, 'Shopper', 'Disabled', '20 December 2026'],
    [`${RAMESH.email}No name given`, 'Admin', 'Active', '13 September 2026'],
  ])
  // The state is a word beside its colour: red for a disabled account, a green dot for an active one.
  expect(table.getByText('Disabled').className).toContain('bg-destructive')
  expect(table.getByText('Active').className).toContain('before:bg-success')
  const entries = within(screen.getByRole('list', { name: 'Accounts' })).getAllByRole('listitem')
  expect(entries).toHaveLength(2)
  const [priya, ramesh] = entries as [HTMLElement, HTMLElement]
  expect(within(priya).getByRole('link', { name: PRIYA.email }).getAttribute('href')).toBe(
    '/admin/users/priya',
  )
  expect(priya.textContent).toContain('Disabled')
  expect(priya.textContent).not.toContain('Admin')
  expect(priya.textContent).toContain('Priya Sharma · Joined 20 December 2026')
  expect(ramesh.textContent).toContain('Admin')
  expect(ramesh.textContent).not.toContain('Disabled')
  expect(ramesh.textContent).toContain('No name given · Joined 13 September 2026')
  expect(api.calls).toEqual([`GET ${USERS}?page=1`])
})

it('asks for what the address says, and keeps it in the fields', async () => {
  const api = standInApi()
  api.answers('get', USERS, listOf([PRIYA], { page: 2, totalItems: 51, totalPages: 2 }))

  await show({ text: 'sharma', role: 'CUSTOMER', status: 'DISABLED', page: '2', utm_source: 'x' })

  expect(api.calls).toEqual([`GET ${USERS}?text=sharma&role=CUSTOMER&status=DISABLED&page=2`])
  const search = within(screen.getByRole('search'))
  expect(search.getByLabelText<HTMLInputElement>('Email address or name').value).toBe('sharma')
  expect(search.getByLabelText<HTMLSelectElement>('Kind of account').value).toBe('CUSTOMER')
  expect(search.getByLabelText<HTMLSelectElement>('State').value).toBe('DISABLED')
  expect(screen.getByText('51 accounts, the newest first')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/admin/users?role=CUSTOMER&status=DISABLED&text=sharma',
  )
})

it('counts one account in words', async () => {
  standInApi().answers('get', USERS, listOf([PRIYA]))

  await show({ text: 'priya' })

  expect(screen.getByText('One account, the newest first')).toBeTruthy()
})

it('names the filters that leave nothing, and takes away one at a time', async () => {
  standInApi().answers('get', USERS, listOf([]))

  await show({ text: 'nobody', role: 'ADMIN', status: 'DISABLED' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  const links = Object.fromEntries(
    screen
      .getAllByRole('link', { name: /^Take away/ })
      .map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
  expect(links).toEqual({
    'Take away nobody': '/admin/users?role=ADMIN&status=DISABLED',
    'Take away Admins': '/admin/users?status=DISABLED&text=nobody',
    'Take away Disabled': '/admin/users?role=ADMIN&text=nobody',
  })
  expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe(
    '/admin/users',
  )
})

it('says when there is no account at all, which is not the same as no match', async () => {
  standInApi().answers('get', USERS, listOf([]))

  await show()

  expect(screen.getByRole('heading', { name: 'No account yet' })).toBeTruthy()
  expect(screen.queryByRole('search')).toBeNull()
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', USERS, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('list')).toBeNull()
})

it('shows boxes in the place of the list while it loads', () => {
  render(<LoadingAccounts />)

  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the accounts')
})
