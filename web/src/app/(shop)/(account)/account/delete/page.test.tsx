// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import DeleteAccountPage from './page'

vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (address: string) => {
    throw new Error(`goes to ${address}`)
  },
}))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))

afterEach(cleanup)

const ME = { email: 'priya@example.com', role: 'CUSTOMER' as const, hasPassword: true, name: null }

const part = (name: string) => within(screen.getByRole('region', { name }))

// W12
it('says whose account it is, what goes, what stays and why, and what to do first', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.answers('get', '/api/v1/me/deletion', { confirmWith: 'PASSWORD', orders: [] })

  render(await DeleteAccountPage())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Delete your account')
  expect(screen.getByText(/This is about the account of/).textContent).toBe(
    'This is about the account of priya@example.com. Once it is deleted, nobody can bring it back.',
  )
  expect(
    part('What goes')
      .getAllByRole('listitem')
      .map((item) => item.textContent),
  ).toEqual([
    'Your name, your email address, and the way you sign in',
    'Your saved addresses, your cart and your wishlist',
    'Your reviews, also those that others can read',
    'Your choices about offers and news by email',
    'The UPI ID or bank account that you gave us to pay back the cash of a returned order',
  ])
  expect(part('What stays').getByText(/8 years/).textContent).toBe(
    'Your orders stay for 8 years, with their invoices and with the credit notes that took an invoice back, because tax law wants them. They hold the name, the address and the phone number that you gave for the delivery.',
  )
  expect(part('What stays').getByText(/We also note/).textContent).toBe(
    'We also note that you asked for this and when, with a number instead of your name.',
  )
  expect(
    part('What to do first')
      .getAllByRole('link')
      .map((link) => [link.textContent, link.getAttribute('href')]),
  ).toEqual([
    ['your orders', '/account/orders'],
    ['My account', '/account'],
  ])
  expect(screen.getByLabelText('Your password')).toBeDefined()
  expect([...api.calls].sort()).toEqual(['GET /api/v1/me', 'GET /api/v1/me/deletion'])
})

it('hands on the orders that stand in the way', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.answers('get', '/api/v1/me/deletion', {
    confirmWith: 'PASSWORD',
    orders: [{ number: 'PK2612-00042', reason: 'NOT_PAID' }],
  })

  render(await DeleteAccountPage())

  expect(screen.getByRole('link', { name: 'Order PK2612-00042' })).toBeDefined()
  expect(screen.queryByRole('button', { name: 'Delete my account' })).toBeNull()
})

// W13
it.each(['unauthenticated', 'account_deleted'] as const)(
  'sends somebody whose session is over (%s) to sign in, and back',
  async (code) => {
    const api = standInApi()
    api.refuses('get', '/api/v1/me', code, 401)
    api.refuses('get', '/api/v1/me/deletion', code, 401)

    const page = await DeleteAccountPage()

    expect(() => render(page)).toThrow('goes to /login?next=%2Faccount%2Fdelete')
  },
)

it('offers an admin nothing to press, and says why', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', { ...ME, role: 'ADMIN' })
  api.refuses('get', '/api/v1/me/deletion', 'account_is_admin', 409)

  render(await DeleteAccountPage())

  expect(screen.getByRole('alert').textContent).toContain("An admin's account cannot be changed")
  expect(screen.queryByRole('button', { name: 'Delete my account' })).toBeNull()
})
