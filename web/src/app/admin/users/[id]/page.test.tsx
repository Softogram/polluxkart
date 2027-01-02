// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import type { Account } from '../words'
import AccountPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/users/priya',
  useRouter: () => ({ refresh: vi.fn() }),
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(cleanup)

const ACCOUNT = '/api/v1/admin/users/{id}'

const PRIYA = {
  id: 'priya',
  email: 'priya.sharma@example.com',
  name: 'Priya Sharma',
  role: 'CUSTOMER',
  status: 'ACTIVE',
  joinedAt: '2026-12-19T20:35:00Z',
  signsInWithPassword: true,
  signsInWithGoogle: true,
  authenticatorSetUp: false,
} satisfies Account

const open = async () =>
  render(
    await AccountPage({
      params: Promise.resolve({ id: 'priya' }),
      searchParams: Promise.resolve({}),
    }),
  )

/** Each term with what stands beside it. */
function details(): Record<string, string> {
  return Object.fromEntries(
    within(screen.getByRole('region', { name: 'How they sign in' }))
      .getAllByRole('term')
      .map((term) => [term.textContent, term.nextElementSibling?.textContent ?? '']),
  )
}

it('shows a shopper in plain words, and offers to disable the account', async () => {
  const api = standInApi()
  api.answers('get', ACCOUNT, PRIYA)

  await open()

  // Look B of #428: the name as the title, its state beside it, and the email address below it.
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Priya Sharma')
  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'AccountsPriya Sharma',
  )
  expect(screen.getByText('Active').className).toContain('before:bg-success')
  expect(screen.getAllByText(PRIYA.email)).toHaveLength(2)
  expect(details()).toEqual({
    'Email address': PRIYA.email,
    Name: 'Priya Sharma',
    'Kind of account': 'Shopper',
    Joined: '20 December 2026 at 2:05 am',
    'Signs in with': 'A password and Google',
  })
  expect(
    within(screen.getByRole('region', { name: 'If the account is misused' })).getByRole('button', {
      name: 'Disable this account',
    }),
  ).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Disable this account' })).toBeTruthy()
  expect(
    screen.getByRole('link', { name: 'Everything done to this account' }).getAttribute('href'),
  ).toBe('/admin/audit?subject=priya')
  expect(screen.getByRole('link', { name: 'Orders of this account' }).getAttribute('href')).toBe(
    '/admin/orders?shopper=priya',
  )
  expect(api.calls).toEqual(['GET /api/v1/admin/users/priya'])
})

it('changes the account that the page shows, and no other', async () => {
  const api = standInApi()
  api.answers('get', ACCOUNT, PRIYA)
  api.answers('put', `${ACCOUNT}/status`, undefined)
  await open()

  await userEvent.click(screen.getByRole('button', { name: 'Disable this account' }))
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Disable the account' }),
  )

  expect(await screen.findByText('Disabled. They are signed out everywhere.')).toBeTruthy()
  expect(api.calls).toContain('PUT /api/v1/admin/users/priya/status')
})

it.each([
  [{ signsInWithPassword: true, signsInWithGoogle: false }, 'A password'],
  [{ signsInWithPassword: false, signsInWithGoogle: true }, 'Google'],
  [{ signsInWithPassword: false, signsInWithGoogle: false }, 'Neither a password nor Google yet'],
])('says how they sign in: %o', async (ways, words) => {
  standInApi().answers('get', ACCOUNT, { ...PRIYA, ...ways, name: null })

  await open()

  expect(details()['Signs in with']).toBe(words)
  expect(details().Name).toBe('No name given')
})

it('names an account without a name by its email address, which breaks anywhere on a phone', async () => {
  const email = 'shopper-bf2f0024-d49d-41e1-b667-8eb0ece00545@example.com'
  standInApi().answers('get', ACCOUNT, { ...PRIYA, email, name: null })

  await open()

  const title = screen.getByRole('heading', { level: 1 })
  expect(title.textContent).toBe(email)
  // A word that does not fit a phone breaks, or it pushes the page past the screen (#428): a title stands in a row
  // of flex, where "break-words" lets no word break below its own width.
  expect(title.className).toContain('wrap-anywhere')
})

it('offers to enable a disabled account again', async () => {
  standInApi().answers('get', ACCOUNT, { ...PRIYA, status: 'DISABLED' })

  await open()

  expect(screen.getByText('Disabled').className).toContain('bg-destructive')
  expect(screen.getByRole('region', { name: 'This account is disabled' })).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Enable this account' })).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Disable this account' })).toBeNull()
})

it.each([true, false])(
  'changes nothing of an admin, and says where that is done (app set up: %s)',
  async (authenticatorSetUp) => {
    standInApi().answers('get', ACCOUNT, { ...PRIYA, role: 'ADMIN', authenticatorSetUp })

    await open()

    expect(details()['Kind of account']).toBe('Admin')
    expect(details()['App for codes']).toBe(authenticatorSetUp ? 'Set up' : 'Not set up yet')
    expect(screen.queryByRole('button')).toBeNull()
    expect(screen.getByText(/added and removed with a command on the shop's computer/)).toBeTruthy()
  },
)

it('does not exist when the account does not', async () => {
  standInApi().refuses('get', ACCOUNT, 'account_not_found', 404)

  await expect(open()).rejects.toThrow('is not found')
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', ACCOUNT, 'service_unavailable', 503)

  await open()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
})
