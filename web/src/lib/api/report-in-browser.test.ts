// @vitest-environment jsdom
import { globSync } from 'node:fs'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from './errors'
import type { ErrorReport } from './error-report'
import { PAGES, reportInBrowser } from './report-in-browser'

const send = vi.fn<typeof fetch>()

beforeEach(() => {
  send.mockReset().mockResolvedValue(new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', send)
  history.replaceState(null, '', '/orders/PK2612-00042?email=asha@example.com#token')
})
afterEach(() => vi.unstubAllGlobals())

const at = (file: string) => `    at r (${file}:1:3482)`
const OURS = at(`${location.origin}/_next/static/chunks/0-pc448.js`)

function broken(stack = OURS, more: object = {}): Error {
  const error = new TypeError('no price for asha@example.com')
  return Object.assign(error, { stack: `TypeError: ${error.message}\n${stack}` }, more)
}

describe('an error in the browser', () => {
  it('is told to the API with nothing about the shopper', () => {
    reportInBrowser(broken())

    expect(send).toHaveBeenCalledExactlyOnceWith('/api/v1/error-reports', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: expect.any(String) as string,
      keepalive: true,
    })
    expect(JSON.parse(send.mock.calls[0]![1]!.body as string)).toEqual({
      where: 'BROWSER',
      name: 'TypeError',
      code: null,
      page: '/orders',
      frames: [{ function: 'r', file: '/_next/static/chunks/0-pc448.js', line: 1, column: 3482 }],
    } satisfies ErrorReport)
  })

  it('is told once, however often React hands it on', () => {
    const error = broken()
    reportInBrowser(error)
    reportInBrowser(error)
    expect(send).toHaveBeenCalledOnce()

    reportInBrowser(broken())
    expect(send).toHaveBeenCalledTimes(2)
  })

  it.each([
    ['/', '/'],
    ['/admin/users/42', '/admin'],
    // An address that does not exist can be anything, such as a name.
    ['/asha-verma', '/other'],
    ['/ordersasha', '/other'],
  ])('at %s names the page %s', (address, page) => {
    history.replaceState(null, '', address)
    reportInBrowser(broken())
    expect(send.mock.calls[0]![1]!.body).toContain(`"page":"${page}"`)
  })

  it.each([
    [
      'a call that the API refused',
      Object.assign(new ApiError({ code: 'not_found', status: 404, requestId: 'r' }), {
        stack: OURS,
      }),
    ],
    ['an error that the server has reported', broken(OURS, { digest: '1234567' })],
    ['a connection that broke off', broken(OURS, { message: 'Failed to fetch' })],
    ['a browser extension', broken(at('chrome-extension://abc/content.js'))],
    ['another website', broken(at('https://ads.example/_next/static/chunks/a.js'))],
    ['what somebody typed into the console', broken(at('<anonymous>'))],
    ['something that is no error', 'asha@example.com'],
    ['nothing, as for a script of another website', null],
  ])('is not told when it is %s', (_, error) => {
    reportInBrowser(error)
    expect(send).not.toHaveBeenCalled()
  })

  it('makes no second error when the report does not arrive', async () => {
    const unhandled = vi.fn()
    process.on('unhandledRejection', unhandled)
    // Not the stand-in of the others: Vitest handles the promise that it returns, so nothing would be unhandled.
    vi.stubGlobal('fetch', () => Promise.reject(new TypeError('Failed to fetch')))

    reportInBrowser(broken())

    await new Promise((resolve) => setTimeout(resolve))
    expect(unhandled).not.toHaveBeenCalled()
    process.off('unhandledRejection', unhandled)
  })
})

/** A page that is missing here would be reported as "/other". */
it('knows the first part of every page', () => {
  const parts = globSync('src/app/**/page.tsx').map((file) =>
    file
      .split('/')
      .slice(2, -1)
      .filter((folder) => !folder.startsWith('('))
      .at(0),
  )
  expect(parts.length).toBeGreaterThan(20)
  expect([...new Set(parts.map((part) => part ?? ''))].sort()).toEqual([...PAGES].sort())
})
