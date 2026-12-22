import type { Route } from 'next'

/**
 * Loads a page from the beginning, for whoever signed in or out. Next.js keeps pages in the memory of
 * the browser, and those were made for the visitor before. The form or page that is left behind does not
 * come back with the browser's back button.
 *
 * It never ends, so a button that waits for it stays busy until the new page is there.
 */
export function openAnew(page: Route): Promise<never> {
  window.location.replace(page)
  return new Promise(() => {})
}

/** Loads another page from the beginning, and the back button leads back here, as from a link. */
export function goTo(page: Route): void {
  window.location.assign(page)
}
