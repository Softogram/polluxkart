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
