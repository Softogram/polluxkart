import { describe, expect, it } from 'vitest'
import { ApiError, unwrap } from './errors'

const PROBLEM = {
  type: 'about:blank',
  title: 'Some fields are not valid',
  status: 422,
  code: 'validation_failed',
  requestId: 'request-1',
  errors: [{ field: 'address.pincode', code: 'invalid_format' }],
}

const failed = (status: number, error: unknown, headers = {}) =>
  Promise.resolve({ error, response: new Response(null, { status, headers }) })

const errorOf = (call: Parameters<typeof unwrap>[0]) =>
  unwrap(call).then(
    () => expect.unreachable('it should have failed'),
    (error: unknown) => error as ApiError,
  )

describe('unwrap', () => {
  it('gives the data of an answer', async () => {
    const answer = { data: { status: 'UP' }, response: new Response() }

    expect(await unwrap(Promise.resolve(answer))).toEqual({ status: 'UP' })
  })

  it('turns an error of the API into an ApiError', async () => {
    const error = await errorOf(failed(422, PROBLEM))

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({
      code: 'validation_failed',
      status: 422,
      requestId: 'request-1',
      fieldErrors: [{ field: 'address.pincode', code: 'invalid_format' }],
    })
  })

  it('keeps how long to wait', async () => {
    const problem = { ...PROBLEM, code: 'rate_limited' }

    expect((await errorOf(failed(429, problem, { 'Retry-After': '1200' }))).waitSeconds).toBe(1200)
    expect((await errorOf(failed(429, problem))).waitSeconds).toBeNull()
  })

  // A proxy's error page, an empty answer, or the health check, which has a form of its own.
  it.each(['<html>Bad gateway</html>', '', undefined, { status: 'DOWN' }, { code: 7 }])(
    'does not trip over an error in another form: %j',
    async (body) => {
      const error = await errorOf(failed(502, body, { 'X-Request-Id': 'request-2' }))

      expect(error).toMatchObject({
        code: 'unreadable_answer',
        status: 502,
        requestId: 'request-2',
        fieldErrors: [],
      })
    },
  )

  it.each([
    ['is not JSON', new SyntaxError('Unexpected token'), 'unreadable_answer'],
    ['broke off', new TypeError('terminated'), 'unreachable'],
    ['took too long', new DOMException('time is up', 'TimeoutError'), 'unreachable'],
  ])('says so when an answer %s', async (_, cause, code) => {
    expect(await errorOf(Promise.reject(cause))).toMatchObject({ code, status: 0, cause })
  })

  // Next.js throws to say that a page must be built for each visitor, and must get that back.
  it.each([
    ['the page itself stopped the call', new DOMException('stopped', 'AbortError')],
    ['Next.js speaks to itself', Object.assign(new Error('x'), { digest: 'DYNAMIC_SERVER_USAGE' })],
  ])('keeps out of it when %s', async (_, thrown) => {
    expect(await errorOf(Promise.reject(thrown))).toBe(thrown)
  })

  it('passes on a call that never got an answer', async () => {
    const unreachable = new ApiError({ code: 'unreachable', status: 0, requestId: 'request-3' })

    expect(await errorOf(Promise.reject(unreachable))).toBe(unreachable)
  })
})
