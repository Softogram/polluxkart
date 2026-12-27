import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ApiError } from './errors'
import type { ErrorReport } from './error-report'
import { reportOnServer } from './report-on-server'

const send = vi.fn<typeof fetch>()

beforeEach(() => {
  send.mockReset().mockResolvedValue(new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', send)
})
afterEach(() => vi.unstubAllGlobals())

const PAGE = '/orders/[number]'

function broken(more: object = {}): Error {
  const error = new TypeError('no price for asha@example.com')
  error.stack = `TypeError: ${error.message}
    at q (/web/.next/server/chunks/ssr/[root-of-the-server]__0.js:1:4607)
    at async z (file:///web/node_modules/.pnpm/next@16.5.3_react@19/node_modules/next/dist/server/app-render.js:12:9)
    at process.processTicksAndRejections (node:internal/process/task_queues:103:5)
    at main (/home/asha/start.js:1:2)`
  return Object.assign(error, more)
}

const told = () => JSON.parse(send.mock.calls[0]![1]!.body as string) as ErrorReport

it('tells the API about an error of the server, with nothing about the shopper', () => {
  reportOnServer(broken({ digest: '3023618742' }), PAGE)

  expect(send).toHaveBeenCalledExactlyOnceWith(
    'http://api:8080/api/v1/error-reports',
    expect.objectContaining({ method: 'POST', signal: expect.any(AbortSignal) as AbortSignal }),
  )
  expect(told()).toEqual({
    where: 'SERVER',
    name: 'TypeError',
    code: null,
    page: PAGE,
    reference: '3023618742',
    frames: [
      {
        function: 'q',
        file: 'server/chunks/ssr/[root-of-the-server]__0.js',
        line: 1,
        column: 4607,
      },
      {
        function: 'z',
        file: 'node_modules/next/dist/server/app-render.js',
        line: 12,
        column: 9,
      },
    ],
  } satisfies ErrorReport)
})

it('leaves out a page or a number of another form', () => {
  reportOnServer(broken({ digest: 'NEXT_NOT_FOUND asha@example.com' }), '/orders?email=asha')
  expect(told()).toMatchObject({ page: '/other', reference: null })
})

it('tells that the API did not answer, and not what the API answered', () => {
  reportOnServer(new ApiError({ code: 'not_found', status: 404, requestId: 'r' }), PAGE)
  reportOnServer(new ApiError({ code: 'internal_error', status: 500, requestId: 'r' }), PAGE)
  reportOnServer('no error', PAGE)
  expect(send).not.toHaveBeenCalled()

  reportOnServer(new ApiError({ code: 'unreachable', status: 0, requestId: null }), PAGE)
  expect(told()).toMatchObject({ name: 'ApiError', code: 'unreachable' })
})

it('does no harm when the API is down', async () => {
  const unhandled = vi.fn()
  process.on('unhandledRejection', unhandled)
  // Not the stand-in of the others: Vitest handles the promise that it returns, so nothing would be unhandled.
  vi.stubGlobal('fetch', () => Promise.reject(new TypeError('fetch failed')))

  reportOnServer(broken(), PAGE)

  await new Promise((resolve) => setTimeout(resolve))
  expect(unhandled).not.toHaveBeenCalled()
  process.off('unhandledRejection', unhandled)
})
