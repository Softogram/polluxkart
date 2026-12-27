import { describe, REPORTS, type ErrorReport } from './error-report'

/** The first part of every page of the shop. Anything else in the address may be somebody's own words. */
export const PAGES = [
  '',
  'about',
  'account',
  'admin',
  'brands',
  'c',
  'cart',
  'checkout',
  'compare',
  'forgot-password',
  'login',
  'orders',
  'p',
  'register',
  'reset-password',
  'search',
  'verify-email',
]

/** React hands one error to several places. */
const reported = new WeakSet<Error>()

/**
 * Tells the API about an error in this browser, which passes it on to Sentry without anything personal (#178). It is
 * loaded with every page, so it is small, and it never fails: the page has trouble enough.
 *
 * Left out is what is no fault of our code, or is reported already: a call to the API that failed, a connection that
 * broke off, an error of the server, which arrives here with a `digest`, and whatever a browser extension does.
 */
export function reportInBrowser(error: unknown) {
  if (!(error instanceof Error) || reported.has(error)) return
  reported.add(error)
  if (error.name === 'ApiError' || 'digest' in error || CONNECTION.test(error.message)) return

  const found = describe(error, fileOf)
  if (!found.frames.length) return
  const first = location.pathname.split('/')[1]!
  const report: ErrorReport = {
    where: 'BROWSER',
    page: '/' + (PAGES.includes(first) ? first : 'other'),
    ...found,
  }
  // It arrives also when the shopper leaves the page at this moment.
  fetch(REPORTS, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(report),
    keepalive: true,
  }).catch(() => {})
}

/** As Chrome, Firefox and Safari say it. */
const CONNECTION = /^(Failed to fetch|NetworkError|Load failed|network error)/

function fileOf(place: string): string | undefined {
  const [, file] = place.split(location.origin)
  return file && /^\/_next\/static\/[\w./~-]+\.js$/.test(file) ? file : undefined
}
