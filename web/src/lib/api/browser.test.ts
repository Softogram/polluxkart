import { beforeEach, expect, it, vi } from 'vitest'

const SHOP = 'https://shop.test'
const ORDERS = '/api/v1/orders'

let sent: { method: string; url: string; token: string | null; body: string }[]
let answers: Record<string, () => Response>

beforeEach(() => {
  vi.resetModules()
  sent = []
  answers = {
    // Its cookie is not there yet, as in Safari.
    'GET /api/v1/csrf': () => Response.json({ token: 'fresh' }),
  }
  vi.stubGlobal('window', { location: { origin: SHOP } })
  vi.stubGlobal('document', { cookie: '' })
  vi.stubGlobal('fetch', async (request: Request) => {
    sent.push({
      method: request.method,
      url: request.url,
      token: request.headers.get('X-XSRF-TOKEN'),
      body: await request.text(),
    })
    const answer = answers[`${request.method} ${new URL(request.url).pathname}`]
    return answer ? answer() : Response.json({ placed: true })
  })
})

const csrfInvalid = () => Response.json({ code: 'csrf_invalid', requestId: 'r' }, { status: 403 })

it('asks the shop it was loaded from, and needs no token to read', async () => {
  const { browserApi } = await import('./browser')

  await browserApi.GET('/api/v1/health')

  expect(sent).toEqual([{ method: 'GET', url: `${SHOP}/api/v1/health`, token: null, body: '' }])
})

it('repeats the token of the cookie on a change', async () => {
  document.cookie = 'theme=light; __Host-XSRF-TOKEN=abc-123; other=1'

  await placeOrder()

  expect(sent).toEqual([
    { method: 'POST', url: SHOP + ORDERS, token: 'abc-123', body: '{"items":1}' },
  ])
})

it('fetches a token first when there is none', async () => {
  await placeOrder()

  expect(sent.map(({ method, token }) => [method, token])).toEqual([
    ['GET', null],
    ['POST', 'fresh'],
  ])
})

it('tries once more with the new token when the old one is refused', async () => {
  document.cookie = '__Host-XSRF-TOKEN=old'
  let refused = false
  answers[`POST ${ORDERS}`] = () => {
    if (refused) return Response.json({ placed: true })
    refused = true
    return csrfInvalid()
  }

  expect((await placeOrder()).status).toBe(200)
  expect(sent.map(({ method, token, body }) => [method, token, body])).toEqual([
    ['POST', 'old', '{"items":1}'],
    ['GET', null, ''],
    ['POST', 'fresh', '{"items":1}'],
  ])
})

it('says what is wrong when the API gives no token', async () => {
  const unavailable = () => Response.json({ code: 'service_unavailable' }, { status: 503 })
  answers = { 'GET /api/v1/csrf': unavailable, [`POST ${ORDERS}`]: unavailable }

  expect((await placeOrder()).status).toBe(503)
})

it('does not go on for ever', async () => {
  document.cookie = '__Host-XSRF-TOKEN=old'
  answers[`POST ${ORDERS}`] = csrfInvalid

  expect((await placeOrder()).status).toBe(403)
  expect(sent.filter(({ method }) => method === 'POST')).toHaveLength(2)
})

it('never repeats a change that was refused for another reason', async () => {
  document.cookie = '__Host-XSRF-TOKEN=old'
  answers[`POST ${ORDERS}`] = () =>
    Response.json({ code: 'forbidden', requestId: 'r' }, { status: 403 })

  expect((await placeOrder()).status).toBe(403)
  expect(sent).toHaveLength(1)
})

/** The API has no address yet that changes something, so this goes past the types. */
async function placeOrder(): Promise<Response> {
  const { browserApi } = await import('./browser')
  const post = browserApi.POST as unknown as (
    path: string,
    init: { body: unknown },
  ) => Promise<{ response: Response }>
  return (await post(ORDERS, { body: { items: 1 } })).response
}
