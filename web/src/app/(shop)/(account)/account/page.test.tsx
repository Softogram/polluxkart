// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import AccountPage from './page'

vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh: vi.fn() }) }))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))

afterEach(cleanup)

const ME = { email: 'priya@example.com', role: 'CUSTOMER' as const, hasPassword: true, name: null }

function choices() {
  return within(screen.getByRole('region', { name: 'Your choices' }))
}

it('says what the shopper agreed to, on which day in India, with both texts', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.answers('get', '/api/v1/me/consents', {
    terms: { version: 'draft', acceptedAt: '2026-12-21T20:00:00Z' },
    // Days later, and in the evening in London, which is already the next day in India.
    marketingEmails: { given: true, since: '2027-01-04T19:00:00Z' },
  })

  render(await AccountPage())

  expect(
    choices().getByText('You asked for offers and news by email on 5 January 2027.'),
  ).toBeDefined()
  expect(choices().getByRole('button').textContent).toBe('Stop offers and news by email')
  const terms = choices().getByText(/You agreed to our/)
  expect(terms.textContent).toBe(
    'You agreed to our Terms and conditions and our Privacy policy on 22 December 2026.',
  )
  expect(
    within(terms)
      .getAllByRole('link')
      .map((link) => link.getAttribute('href')),
  ).toEqual(['/terms', '/privacy'])
})

it('says nothing about the terms for an account from before the records', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.answers('get', '/api/v1/me/consents', {
    terms: null,
    marketingEmails: { given: false, since: '2026-12-20T10:00:00Z' },
  })

  render(await AccountPage())

  expect(choices().queryByText(/You agreed to our/)).toBeNull()
  expect(choices().getByText('You have not asked for offers and news by email.')).toBeDefined()
  expect(choices().getByRole('button').textContent).toBe('Send me offers and news by email')
})

// P14
it('leads first to the orders, then to the rest of the account', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.answers('get', '/api/v1/me/consents', {
    terms: null,
    marketingEmails: { given: false, since: '2026-12-20T10:00:00Z' },
  })

  render(await AccountPage())

  const links = within(screen.getAllByRole('list')[0]!).getAllByRole('link')
  expect(links.map((link) => [link.textContent, link.getAttribute('href')])).toEqual([
    ['Your orders', '/account/orders'],
    ['Your addresses', '/account/addresses'],
    ['Your wishlist', '/account/wishlist'],
    ['Your password and your devices', '/account/security'],
  ])
})

it('offers a copy of the data under its own heading', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.answers('get', '/api/v1/me/consents', {
    terms: null,
    marketingEmails: { given: false, since: null },
  })

  render(await AccountPage())

  const data = within(screen.getByRole('region', { name: 'Your data' }))
  expect(data.getByRole('button').textContent).toBe('Download a copy of my data')
  expect(api.calls.filter((call) => call.includes('data-export'))).toEqual([])
})

// W15
it.each([
  ['a shopper', 'CUSTOMER', ['/account/delete']],
  ['no admin, whose account stays', 'ADMIN', []],
] as const)('leads %s to the page that deletes the account', async (_, role, links) => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', { ...ME, role })
  api.answers('get', '/api/v1/me/consents', {
    terms: null,
    marketingEmails: { given: false, since: null },
  })

  render(await AccountPage())

  const data = within(screen.getByRole('region', { name: 'Your data' }))
  expect(data.queryAllByRole('link').map((link) => link.getAttribute('href'))).toEqual(links)
})

it('fails as a whole when the choices cannot be read', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', ME)
  api.refuses('get', '/api/v1/me/consents', 'service_unavailable', 503)

  render(await AccountPage())

  expect(screen.queryByRole('region', { name: 'Your choices' })).toBeNull()
  expect(screen.queryByRole('button', { name: /offers/ })).toBeNull()
  expect(screen.queryByRole('button', { name: /copy of my data/ })).toBeNull()
})
