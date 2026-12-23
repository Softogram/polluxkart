// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import AdminPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (address: string) => {
    throw new Error(`goes to ${address}`)
  },
  notFound: () => {
    throw new Error('is not found')
  },
}))

afterEach(cleanup)

const open = async () => render(await AdminPage())

it('opens for an admin', async () => {
  const account = { email: 'priya@example.com', role: 'ADMIN', hasPassword: true } as const
  standInApi().answers('get', '/api/v1/me', account)

  await open()

  const page = within(screen.getByRole('main'))
  expect(page.getByText('priya@example.com')).toBeTruthy()
  expect(page.getByRole('link', { name: 'Categories' })).toBeTruthy()
  expect(page.getByRole('link', { name: 'Accounts' }).getAttribute('href')).toBe('/admin/users')
  expect(page.getByRole('link', { name: 'Delivery fee' }).getAttribute('href')).toBe(
    '/admin/delivery-fee',
  )
  expect(page.getByRole('link', { name: 'Cash on Delivery' }).getAttribute('href')).toBe(
    '/admin/cash-on-delivery',
  )
  expect(page.getByRole('link', { name: 'History of changes' }).getAttribute('href')).toBe(
    '/admin/audit',
  )
  // The daily work comes first.
  const [orders] = page.getAllByRole('listitem')
  expect(within(orders!).getByRole('link').getAttribute('href')).toBe('/admin/orders')
  expect(orders!.textContent).toBe(
    'OrdersEvery order, to find the ones to pack and send, and to answer a shopper about theirs.',
  )
})

it('does not exist for a shopper', async () => {
  const account = { email: 'priya@example.com', role: 'CUSTOMER', hasPassword: true } as const
  standInApi().answers('get', '/api/v1/me', account)

  await expect(open()).rejects.toThrow('is not found')
})

it.each([
  ['unauthenticated', 401, 'goes to /login?next=%2Fadmin'],
  ['totp_required', 403, 'goes to /login/code?next=%2Fadmin'],
] as const)('leads to the next step of signing in (%s)', async (code, status, where) => {
  standInApi().refuses('get', '/api/v1/me', code, status)

  await expect(open()).rejects.toThrow(where)
})
