// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { AccountLink } from './AccountLink'

const WHO = '/api/v1/auth/session'

let address = new URL('https://shop')
vi.mock('next/navigation', () => ({
  usePathname: () => address.pathname,
  useSearchParams: () => address.searchParams,
}))

beforeEach(() => {
  address = new URL('https://shop/about')
})
afterEach(cleanup)

const link = async (name: string) =>
  (await screen.findByRole('link', { name })).getAttribute('href')

it.each([
  ['/about', '/login?next=%2Fabout'],
  ['/search?q=galaxy+a56&page=2', '/login?next=%2Fsearch%3Fq%3Dgalaxy%2Ba56%26page%3D2'],
  // Nobody who has just signed in wants to see the sign-in page again.
  ['/login?next=/account', '/login'],
  ['/register', '/login'],
])('lets a stranger at %s sign in, and come back', async (page, expected) => {
  address = new URL(page, 'https://shop')
  const api = standInApi()
  api.answers('get', WHO, { signedIn: false, name: null })
  render(<AccountLink />)

  expect(await link('Sign in')).toBe(expected)
  expect(api.calls).toHaveLength(1)
})

it('says whose account it is', async () => {
  standInApi().answers('get', WHO, { signedIn: true, name: 'Priya Sharma' })
  render(<AccountLink />)

  expect(await link('Account of Priya Sharma')).toBe('/account')
})

it('needs no name for an account that has none', async () => {
  const api = standInApi()
  api.answers('get', WHO, { signedIn: false, name: null })
  render(<AccountLink />)
  await link('Sign in')
  cleanup()

  api.answers('get', WHO, { signedIn: true, name: null })
  render(<AccountLink />)

  expect(await link('Account')).toBe('/account')
})

it('leads to the account when nobody knows, because that page asks again', async () => {
  const api = standInApi()
  api.answers('get', WHO, { signedIn: false, name: null })
  render(<AccountLink />)
  await link('Sign in')
  cleanup()

  api.refuses('get', WHO, 'service_unavailable', 503)
  render(<AccountLink />)

  expect(await link('Account')).toBe('/account')
})

it('asks again when the back button brings the page back as it was', async () => {
  const api = standInApi()
  api.answers('get', WHO, { signedIn: true, name: 'Priya' })
  render(<AccountLink />)
  await link('Account of Priya')

  api.answers('get', WHO, { signedIn: false, name: null })
  const shown = (persisted: boolean) =>
    window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted }))
  shown(false)
  expect(api.calls).toHaveLength(1)
  shown(true)

  expect(await link('Sign in')).toBe('/login?next=%2Fabout')
})
