import { describe, expect, it } from 'vitest'
import { pageAfterSignIn, signInAddress } from './sign-in'

describe('the way through the sign-in page', () => {
  it('leads back to where the shopper was', () => {
    const address = new URL(signInAddress('/search?q=phone&brand=a b#top'), 'https://shop.test')

    expect(address.pathname).toBe('/login')
    expect(pageAfterSignIn(address.searchParams.get('next'))).toBe(
      '/search?q=phone&brand=a%20b#top',
    )
  })

  it.each([
    ['/login', '/login'],
    ['/login?next=/account', '/login'],
    ['/reset-password#secret', '/login'],
    // An admin is on the way to somewhere else there.
    ['/login/code?next=/admin', '/login?next=%2Flogin%2Fcode%3Fnext%3D%2Fadmin'],
    ['/registered-mail', '/login?next=%2Fregistered-mail'],
  ])('from %s does not lead back to a page about signing in', (page, expected) => {
    expect(signInAddress(page)).toBe(expected)
  })

  // Otherwise a link to our real sign-in page could end on a copy of our shop.
  it.each([
    'https://evil.test/account',
    '//evil.test',
    '/\\evil.test',
    '\\\\evil.test',
    '/\t/evil.test',
    ' //evil.test',
    '/.//evil.test',
    '/shop/..//evil.test',
    'javascript:alert(1)',
    'https:evil.test',
    'account',
    '',
    null,
    undefined,
  ])('never leads to another website: %j', (next) => {
    expect(pageAfterSignIn(next)).toBe('/')
  })
})
