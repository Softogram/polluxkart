import { afterEach, expect, it, vi } from 'vitest'
import { ApiError } from './errors'
import { sendWithin } from './send'

afterEach(() => vi.unstubAllGlobals())

const request = () =>
  new Request('http://api.test/api/v1/health', { headers: { 'X-Request-Id': 'request-1' } })

it('says so when nobody answers', async () => {
  const cause = new TypeError('fetch failed')
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(cause))

  const error = await sendWithin(1_000)(request()).catch((e: unknown) => e)

  expect(error).toBeInstanceOf(ApiError)
  expect(error).toMatchObject({ code: 'unreachable', status: 0, requestId: 'request-1', cause })
})

it('stops waiting for an answer that does not come', async () => {
  vi.stubGlobal('fetch', neverAnswers)

  await expect(sendWithin(20)(request())).rejects.toMatchObject({ code: 'unreachable' })
})

it('does not call it an error when the page itself stops the call', async () => {
  vi.stubGlobal('fetch', neverAnswers)
  const page = new AbortController()

  const call = sendWithin(1_000)(new Request(request(), { signal: page.signal }))
  page.abort()

  await expect(call).rejects.toMatchObject({ name: 'AbortError' })
})

/** Like the real one, it ends only when its signal says so. */
function neverAnswers(_: Request, { signal }: { signal: AbortSignal }) {
  return new Promise((_resolve, reject) => {
    signal.addEventListener('abort', () => reject(signal.reason as Error))
  })
}
