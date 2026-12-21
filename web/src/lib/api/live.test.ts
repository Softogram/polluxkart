import { beforeEach, expect, it, vi } from 'vitest'

let visitor: Headers
let sent: { request: Request; init: RequestInit & { next?: unknown } }[]

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(visitor) }))

beforeEach(() => {
  vi.resetModules()
  vi.stubEnv('API_INTERNAL_URL', 'http://api:8080')
  visitor = new Headers({
    cookie: '__Host-session=secret',
    'x-forwarded-for': '203.0.113.7',
    'x-request-id': 'page-request-1',
    authorization: 'Basic abc',
    'user-agent': 'Phone',
  })
  sent = []
  vi.stubGlobal('fetch', (request: Request, init: RequestInit) => {
    sent.push({ request, init })
    return Promise.resolve(Response.json({ items: [] }))
  })
})

const ask = async () => {
  const { liveApi } = await import('./live')
  await liveApi.GET('/api/v1/availability', { params: { query: { sku: ['a', 'b'] } } })
}

// A page that uses it stays a page for everybody, and the API still limits a flood of them.
it('passes on who is asking, and never a cookie', async () => {
  await ask()

  expect(sent[0]?.request.url).toBe('http://api:8080/api/v1/availability?sku=a&sku=b')
  expect(Object.fromEntries(sent[0]!.request.headers)).toEqual({
    'x-forwarded-for': '203.0.113.7',
    'x-request-id': 'page-request-1',
  })
})

it('sends no cookie when the page sets one either', async () => {
  const { liveApi } = await import('./live')

  await liveApi.GET('/api/v1/availability', {
    params: { query: { sku: ['a'] } },
    headers: { Cookie: '__Host-session=secret', Authorization: 'Bearer x' },
  })

  expect(sent[0]!.request.headers.has('cookie')).toBe(false)
  expect(sent[0]!.request.headers.has('authorization')).toBe(false)
})

it('gives the request an id when the visitor brought none', async () => {
  visitor = new Headers()

  await ask()

  expect(sent[0]?.request.headers.get('x-request-id')).toMatch(/^[0-9a-f-]{36}$/)
  expect(sent[0]?.request.headers.has('x-forwarded-for')).toBe(false)
})

// Kept, it could claim stock that was sold an hour ago.
it('keeps no answer, and names no tag', async () => {
  await ask()

  expect(sent[0]?.request.cache).toBe('no-store')
  expect(sent[0]?.init.next).toBeUndefined()
})

it('gives up after three seconds', async () => {
  vi.useFakeTimers()
  vi.stubGlobal(
    'fetch',
    (_: Request, { signal }: RequestInit) =>
      new Promise((_resolve, reject) =>
        signal!.addEventListener('abort', () => reject(signal!.reason as Error)),
      ),
  )
  const { liveApi } = await import('./live')

  const asked = liveApi.GET('/api/v1/availability', { params: { query: { sku: ['a'] } } })
  const failed = expect(asked).rejects.toMatchObject({ code: 'unreachable' })
  await vi.advanceTimersByTimeAsync(2_999)
  await vi.advanceTimersByTimeAsync(1)

  await failed
  vi.useRealTimers()
})

it('refuses to be part of a browser', async () => {
  vi.doMock('server-only', () => {
    throw new Error('this is a browser')
  })

  await expect(import('./live')).rejects.toThrow()

  vi.doUnmock('server-only')
})
