import type { components } from './schema'

/** What the API takes about an error of the website (#178). It has no place for a message, an address or a name. */
export type ErrorReport = components['schemas']['WebsiteError']
type Call = ErrorReport['frames'][number]

export const REPORTS = '/api/v1/error-reports'

/** The most calls that the API takes. */
const MOST_CALLS = 30

/** One line of a stack trace, as Chrome and Node write it, or as Safari and Firefox do. */
const LINE = /^(?:\s*at (?:(.+) \()?|(.*)@)(.+):(\d+):(\d+)\)?$/

/**
 * Says what kind of error it is and where it happened, and never what it says: a message can repeat what somebody
 * typed. `fileOf` finds a file of ours in a place that the stack trace names, and every other place is left out.
 */
export function describe(
  error: Error,
  fileOf: (place: string) => string | undefined,
): Pick<ErrorReport, 'name' | 'code' | 'frames'> {
  const frames: Call[] = []
  for (const line of (error.stack ?? '').split('\n')) {
    const [, chrome, safari, place = '', row, column] = LINE.exec(line) ?? []
    const file = fileOf(place)
    if (file && frames.length < MOST_CALLS) {
      frames.push({ function: nameIn(chrome ?? safari), file, line: +row!, column: +column! })
    }
  }
  return {
    name: /^[A-Z][A-Za-z]{2,59}$/.test(error.name) ? error.name : 'Error',
    code: codeOf(error),
    frames,
  }
}

/** Our own code of a failed call, or the number that React gives its errors in place of a sentence. */
function codeOf(error: Error & { code?: unknown }): string | null {
  if (typeof error.code === 'string' && /^[a-z][a-z_]{0,59}$/.test(error.code)) return error.code
  const react = /^Minified React error #(\d{1,4});/.exec(error.message)
  return react && `react-${react[1]}`
}

/** Chrome writes "async Shop.sell [as onClick]", and nothing for a function without a name. */
function nameIn(written = ''): string {
  const name = written.replace(/^(async|new) /, '').replace(/ \[as .*/, '')
  return /^[\w.$<>]{1,100}$/.test(name) ? name : '<anonymous>'
}
