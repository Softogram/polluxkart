import type { paths } from './schema'

const START = '/api/v1/auth/google/start' satisfies keyof paths

/** Where a link to sign in with Google leads. The browser opens it, and comes back to the given page. */
export function googleSignInAddress(next: string): string {
  return `${START}?next=${encodeURIComponent(next)}`
}
