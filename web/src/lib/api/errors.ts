import type { components } from './schema'

type Problem = components['schemas']['Problem']
export type FieldError = components['schemas']['ProblemField']

/** The API's own codes, and two for when there was no answer of the API to read. */
export type ErrorCode = Problem['code'] | 'unreachable' | 'unreadable_answer'

interface Details {
  code: ErrorCode
  status: number
  requestId: string | null
  fieldErrors?: FieldError[]
  waitSeconds?: number | null
  cause?: unknown
}

/** Every call to the API that fails ends as one of these. */
export class ApiError extends Error {
  readonly code: ErrorCode
  /** 0 when no answer came. */
  readonly status: number
  /** What a shopper tells us, so that we find the log lines of this request. */
  readonly requestId: string | null
  readonly fieldErrors: FieldError[]
  /** How long to wait before the next try, when it was too often. */
  readonly waitSeconds: number | null

  constructor(details: Details) {
    const { code, status, requestId, fieldErrors = [], waitSeconds = null, cause } = details
    super(`${code} (status ${status}, request ${requestId ?? 'unknown'})`, { cause })
    this.name = 'ApiError'
    this.code = code
    this.status = status
    this.requestId = requestId
    this.fieldErrors = fieldErrors
    this.waitSeconds = waitSeconds
  }
}

/** Nobody is signed in here any more, also because the account itself is gone (#167). */
export const isSignedOut = (error: unknown): boolean =>
  error instanceof ApiError &&
  (error.code === 'unauthenticated' || error.code === 'account_deleted')

/** Gives the data of a call, or throws an ApiError. Every call to the API goes through here. */
export async function unwrap<T>(
  call: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<T> {
  const { data, error, response } = await call.catch(failedOnTheWay)
  if (response.ok) return data as T

  if (isProblem(error)) {
    throw new ApiError({
      ...error,
      status: response.status,
      fieldErrors: error.errors ?? [],
      waitSeconds: Number(response.headers.get('Retry-After')) || null,
    })
  }
  throw new ApiError({
    code: 'unreadable_answer',
    status: response.status,
    requestId: response.headers.get('X-Request-Id'),
  })
}

function failedOnTheWay(thrown: unknown): never {
  const code = codeOf(thrown)
  // Anything else is not about the API. Next.js, for example, throws to steer how a page is built.
  if (!code) throw thrown
  throw new ApiError({ code, status: 0, requestId: null, cause: thrown })
}

/** An answer can still fail after it began: it was not JSON, it broke off, or it took too long. */
function codeOf(thrown: unknown): ErrorCode | null {
  if (thrown instanceof SyntaxError) return 'unreadable_answer'
  if (thrown instanceof TypeError) return 'unreachable'
  if (thrown instanceof DOMException && thrown.name === 'TimeoutError') return 'unreachable'
  return null
}

function isProblem(body: unknown): body is Problem {
  return (
    typeof body === 'object' &&
    body !== null &&
    'code' in body &&
    typeof body.code === 'string' &&
    'requestId' in body &&
    typeof body.requestId === 'string'
  )
}
