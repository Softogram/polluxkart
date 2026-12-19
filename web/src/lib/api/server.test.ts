import { beforeEach, expect, it, vi } from 'vitest'

let visitor: Headers
let sent: Request[]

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
  vi.stubGlobal('fetch', (request: Request) => {
    sent.push(request)
    return Promise.resolve(Response.json({ status: 'UP' }))
  })
})

it('passes on who is asking, and nothing else the visitor sent', async () => {
  const { serverApi } = await import('./server')

  await serverApi.GET('/api/v1/health')

  expect(sent[0]?.url).toBe('http://api:8080/api/v1/health')
  expect(Object.fromEntries(sent[0]!.headers)).toEqual({
    cookie: '__Host-session=secret',
    'x-forwarded-for': '203.0.113.7',
    'x-request-id': 'page-request-1',
  })
})

it('gives the request an id when the visitor brought none', async () => {
  visitor = new Headers()
  const { serverApi } = await import('./server')

  await serverApi.GET('/api/v1/health')

  expect(sent[0]?.headers.get('x-request-id')).toMatch(/^[0-9a-f-]{36}$/)
  expect(sent[0]?.headers.has('cookie')).toBe(false)
})

it('keeps no answer for the next visitor', async () => {
  const { serverApi } = await import('./server')

  await serverApi.GET('/api/v1/health')

  expect(sent[0]?.cache).toBe('no-store')
})

it.each(['./server', './catalog'])('%s refuses to be part of a browser', async (file) => {
  vi.doMock('server-only', () => {
    throw new Error('this is a browser')
  })

  await expect(import(file)).rejects.toThrow()

  vi.doUnmock('server-only')
})
