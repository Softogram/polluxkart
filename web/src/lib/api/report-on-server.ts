import 'server-only'
import { describe, REPORTS, type ErrorReport } from './error-report'

/**
 * Tells the API about an error on this server, which passes it on to Sentry without anything personal (#178). Nobody
 * waits for it. When the API cannot be reached, the error is in this server's log only, like every other one.
 *
 * Left out is a call that the API itself answered with an error: it has reported its own.
 */
export function reportOnServer(error: unknown, page: string) {
  if (!(error instanceof Error) || isAnswerOfTheApi(error)) return

  const report: ErrorReport = {
    where: 'SERVER',
    page: /^\/[a-z()[\]/_-]{0,149}$/.test(page) ? page : '/other',
    reference: referenceOf(error),
    ...describe(error, fileOf),
  }
  fetch(process.env.API_INTERNAL_URL + REPORTS, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(report),
    cache: 'no-store',
    signal: AbortSignal.timeout(3_000),
  }).catch(() => {})
}

/** With the status 0, no answer came at all. */
function isAnswerOfTheApi(error: Error & { status?: unknown }): boolean {
  return error.name === 'ApiError' && error.status !== 0
}

/** The number that the shopper reads on the page, and that this server's log has too. */
function referenceOf({ digest }: Error & { digest?: unknown }): string | null {
  return typeof digest === 'string' && /^\d{1,12}(@E\d{1,5})?$/.test(digest) ? digest : null
}

/** From the folder of the build, or from the name of a library. Where the server keeps them is nobody's business. */
function fileOf(place: string): string | undefined {
  const file = /.*\/(node_modules\/.+)$/.exec(place)?.[1] ?? /\/\.next\/(.+)$/.exec(place)?.[1]
  return file && /^[\w./@+()[\]~-]{1,250}\.[a-z]{2,3}$/.test(file) ? file : undefined
}
