import type { Route } from 'next'

/** Pages that nobody needs any more once they are signed in. */
const ON_THE_WAY_IN = /^\/(login|register|verify-email|forgot-password|reset-password)(?![^?#])/

/** The sign-in page, which leads back to the given page afterwards. */
export function signInAddress(page: string): Route {
  if (ON_THE_WAY_IN.test(page)) return '/login'
  return `/login?next=${encodeURIComponent(page)}` as Route
}

/** Where an admin enters the code from their phone, which leads on to the given page. */
export function codeAddress(page: string): Route {
  return `/login/code?next=${encodeURIComponent(page)}` as Route
}

/**
 * Where to go after signing in. Anybody can write this part of a link, so it only leads to a page
 * of ours. Otherwise our real sign-in page could send a shopper on to a copy of the shop.
 */
export function pageAfterSignIn(next: string | null | undefined): Route {
  const home = '/' as Route
  if (!next?.startsWith('/')) return home

  // The browser's own reading decides: it takes "//other.site" and "/\other.site" for addresses.
  const ours = 'https://ours.invalid'
  const address = URL.parse(next, ours)
  if (address?.origin !== ours) return home
  const page = address.pathname + address.search + address.hash
  // It also shortens "/.//other.site", which is ours, to "//other.site", which is not.
  return page.startsWith('//') ? home : (page as Route)
}
