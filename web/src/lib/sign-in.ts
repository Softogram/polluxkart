import type { Route } from 'next'

/** The sign-in page, which leads back to the given page afterwards. */
export function signInAddress(page: string): Route {
  return `/login?next=${encodeURIComponent(page)}` as Route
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
