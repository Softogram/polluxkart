// A stand-in for Razorpay, for the local shop and for tests. How to use it: README.md in this folder.
// Node alone, with nothing to install: `node stand-in.mjs`.

import { readFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { Book, json, notAbout, Refusal } from './razorpay.mjs'
import { Webhooks } from './webhooks.mjs'

const settings = {
  port: Number(process.env.PORT ?? 8070),
  keyId: process.env.RAZORPAY_KEY_ID ?? 'rzp_test_StandInOnly000',
  keySecret: process.env.RAZORPAY_KEY_SECRET ?? 'only-for-the-stand-in-of-razorpay',
  webhookSecret: process.env.RAZORPAY_WEBHOOK_SECRET ?? 'only-for-the-stand-in-webhooks',
  webhookAddress: process.env.RAZORPAY_WEBHOOK_ADDRESS || null,
  webhooks: process.env.RAZORPAY_WEBHOOKS ?? (process.env.RAZORPAY_WEBHOOK_ADDRESS ? 'auto' : 'held'),
}

// A live key opens a real account with real money. The stand-in never takes one, so nobody can
// believe that something worked with live keys when it only worked here.
if (!settings.keyId.startsWith('rzp_test_')) {
  console.error('The stand-in for Razorpay takes only a key id that begins with rzp_test_, never a live one.')
  process.exit(1)
}
if (settings.webhooks !== 'auto' && settings.webhooks !== 'held') {
  console.error('RAZORPAY_WEBHOOKS is auto or held.')
  process.exit(1)
}

const book = new Book({
  accountId: 'acc_StandInOnly000',
  keySecret: settings.keySecret,
  webhookSecret: settings.webhookSecret,
  webhooks: settings.webhooks,
})
const webhooks = new Webhooks({ address: settings.webhookAddress })
book.onEvent((event) => webhooks.automatically(event))

const here = new URL('.', import.meta.url)
const files = {
  '/v1/checkout.js': ['application/javascript; charset=utf-8', readFileSync(new URL('checkout.js', here))],
  '/_stub/checkout': ['text/html; charset=utf-8', readFileSync(new URL('window.html', here))],
}

/** Answers that a test asked for in place of the next real ones, such as a failing server. */
let faults = []
/** What arrived at the stand-in's own receiver of webhooks, and how it answers. */
let sink = { status: 200, delay_ms: 0, received: [] }

const FAILING = {
  429: ['BAD_REQUEST_ERROR', 'Too many requests'],
  500: ['SERVER_ERROR', 'The server encountered an error. The incident has been reported to admins.'],
  502: ['GATEWAY_ERROR', 'The gateway did not answer in time.'],
  503: ['SERVER_ERROR', 'The service is not available just now.'],
  504: ['GATEWAY_ERROR', 'The gateway did not answer in time.'],
}

// A delay promises that the answer comes no sooner. setTimeout alone may end up to a millisecond early, because Node
// counts it in whole milliseconds, so wait out whatever is left by the exact clock.
const sleep = async (milliseconds) => {
  const until = performance.now() + milliseconds
  for (let left = milliseconds; left > 0; left = until - performance.now()) {
    await new Promise((done) => setTimeout(done, Math.ceil(left)))
  }
}

// A path with * for one part of it, such as /v1/payments/*/refund.
const matches = (pattern, path) => {
  const wanted = pattern.split('/')
  const asked = path.split('/')
  return wanted.length === asked.length && wanted.every((part, index) => part === '*' || part === asked[index])
}

// ---------------------------------------------------------------------------- the addresses

const routes = [
  // Razorpay's API, with the key id and key secret as a user and password.
  ['POST', '/v1/orders', ({ body }) => book.createOrder(body)],
  ['GET', '/v1/orders', ({ query }) => book.ordersWithReceipt(query.receipt)],
  ['GET', '/v1/orders/:id', ({ id }) => book.order(id)],
  ['GET', '/v1/orders/:id/payments', ({ id }) => book.paymentsOf(id)],
  ['GET', '/v1/payments/:id', ({ id }) => book.payment(id)],
  ['POST', '/v1/payments/:id/capture', ({ id, body }) => book.capture(id, body)],
  [
    'POST',
    '/v1/payments/:id/refund',
    ({ id, body, headers }) => book.refund(id, body, headers['x-refund-idempotency']),
  ],
  ['GET', '/v1/payments/:id/refunds', ({ id }) => book.refundsOf(id)],
  ['GET', '/v1/payments/:id/refunds/:other', ({ id, other }) => paymentsRefund(id, other)],
  ['GET', '/v1/refunds/:id', ({ id }) => book.refundById(id)],

  // The window of the stand-in for Checkout. It knows the key id only, as Razorpay's own does.
  ['GET', '/_stub/checkout/order', ({ query }) => withKey(query.key, () => book.orderForWindow(query.order_id))],
  [
    'POST',
    '/_stub/checkout/pay',
    ({ body }) =>
      withKey(body.key, () => {
        // What the shopper chose in the window. The amount is the order's, whatever the shop's page says.
        const { outcome, method, reason, email, contact, description } = body
        const paid = book.pay(body.order_id, { outcome, method, reason, email, contact, description })
        return paid.payment.status === 'created' ? { pending: paid.payment.id } : paid
      }),
  ],

  // What tests do.
  ['GET', '/_stub/health', () => ({ status: 'UP', key_id: settings.keyId, webhooks: settings.webhooks })],
  ['POST', '/_stub/orders/:id/payments', ({ id, body }) => book.pay(id, body)],
  ['PUT', '/_stub/orders/:id/webhooks', ({ id, body }) => book.sendEventsOf(id, body.webhooks) ?? {}],
  ['POST', '/_stub/payments/:id/settle', ({ id, body }) => book.settle(id, body)],
  ['PUT', '/_stub/payments/:id/refunds-begin', ({ id, body }) => book.refundsBegin(id, body.status) ?? {}],
  ['POST', '/_stub/refunds/:id/settle', ({ id, body }) => book.settleRefund(id, body.status)],
  ['GET', '/_stub/refunds', ({ query }) => book.recordedRefunds(query)],
  ['GET', '/_stub/events', ({ query }) => book.recordedEvents(query)],
  ['POST', '/_stub/events/:id/send', ({ id, body }) => send(book.event(id), body)],
  ['POST', '/_stub/faults', ({ body }) => addFault(body)],
  ['DELETE', '/_stub/faults', () => ((faults = []), {})],
  ['POST', '/_stub/sink', receive],
  ['GET', '/_stub/sink', ({ query }) => sink.received.filter((each) => !query.event_id || each.event_id === query.event_id)],
  ['PUT', '/_stub/sink', ({ body }) => ((sink = { ...sink, status: body.status ?? 200, delay_ms: body.delay_ms ?? 0 }), {})],
  ['DELETE', '/_stub/sink', () => ((sink = { status: 200, delay_ms: 0, received: [] }), {})],
]

function paymentsRefund(paymentId, refundId) {
  const refund = book.refundById(refundId)
  if (refund.payment_id !== book.payment(paymentId).id) throw new Refusal(400, 'The id provided does not exist')
  return refund
}

function withKey(key, then) {
  if (key !== settings.keyId) throw new Refusal(401, 'The key id is not this account\'s', notAbout)
  return then()
}

async function send(event, how) {
  if (!webhooks.address) throw new Refusal(400, 'The stand-in has no RAZORPAY_WEBHOOK_ADDRESS to send to')
  if (how.times !== undefined && !(Number.isInteger(how.times) && how.times >= 1 && how.times <= 50)) {
    throw new Refusal(400, 'times is from 1 to 50')
  }
  if (how.signature !== undefined && how.signature !== 'right' && how.signature !== 'wrong') {
    throw new Refusal(400, 'signature is right or wrong')
  }
  return { deliveries: await webhooks.send(event, how) }
}

function addFault({ method, path, status, delay_ms: delay = 0, drop = false, times = 1 }) {
  if (typeof method !== 'string' || typeof path !== 'string' || !path.startsWith('/v1/')) {
    throw new Refusal(400, 'A fault names a method and a path of /v1/')
  }
  if (status !== undefined && !(status in FAILING)) {
    throw new Refusal(400, `status is one of ${Object.keys(FAILING).join(', ')}`)
  }
  if (!(Number.isInteger(times) && times >= 1) || !(Number.isInteger(delay) && delay >= 0)) {
    throw new Refusal(400, 'times is at least 1, and delay_ms a whole number')
  }
  faults.push({ method: method.toUpperCase(), path, status, delay, drop, times })
  return {}
}

async function receive({ body, raw, headers }) {
  sink.received.push({
    at: new Date().toISOString(),
    event_id: headers['x-razorpay-event-id'] ?? null,
    signature: headers['x-razorpay-signature'] ?? null,
    content_type: headers['content-type'] ?? null,
    user_agent: headers['user-agent'] ?? null,
    body: raw,
    event: body.event ?? null,
  })
  await sleep(sink.delay_ms)
  return [sink.status, {}]
}

// ---------------------------------------------------------------------------- the server

function find(method, path) {
  for (const [wanted, pattern, handle] of routes) {
    if (wanted !== method) continue
    const names = []
    const expression = new RegExp(
      '^' + pattern.replace(/:(\w+)/g, (_, name) => (names.push(name), '([^/]+)')) + '$',
    )
    const found = path.match(expression)
    if (found) return { handle, values: Object.fromEntries(names.map((name, index) => [name, found[index + 1]])) }
  }
  return null
}

/** The key id and key secret that a request came with, as a user and password. */
function keyOf(authorization) {
  const [kind, encoded] = (authorization ?? '').split(' ')
  if (kind !== 'Basic' || !encoded) return null
  const text = Buffer.from(encoded, 'base64').toString()
  const colon = text.indexOf(':')
  return colon < 0 ? null : { id: text.slice(0, colon), secret: text.slice(colon + 1) }
}

async function read(request) {
  const chunks = []
  let size = 0
  for await (const chunk of request) {
    size += chunk.length
    if (size > 1_000_000) throw new Refusal(413, 'The request is too large', notAbout)
    chunks.push(chunk)
  }
  return Buffer.concat(chunks).toString('utf8')
}

function answer(response, status, value, path) {
  if (response.headersSent || response.destroyed) return
  // Razorpay's own answers as Razorpay writes them, and the stand-in's controls as plain JSON.
  const text = path.startsWith('/v1/') ? json(value) : JSON.stringify(value)
  response.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' })
  response.end(text)
}

async function handle(request, response) {
  const url = new URL(request.url, 'http://stand-in')
  const path = url.pathname
  const method = request.method
  // The whole request first, as Razorpay has it before it is slow: a request that waits past the shop's time to
  // answer is still handled, as when Razorpay made a refund and its answer never came.
  const raw = await read(request)

  const fault = faults.find((each) => each.times > 0 && each.method === method && matches(each.path, path))
  if (fault) {
    fault.times -= 1
    faults = faults.filter((each) => each.times > 0)
    await sleep(fault.delay)
    if (fault.drop) return request.socket.destroy()
    if (fault.status) {
      const [code, description] = FAILING[fault.status]
      return answer(response, fault.status, new Refusal(fault.status, description, { code, ...notAbout }).body, path)
    }
  }

  if ((method === 'GET' || method === 'HEAD') && path in files) {
    const [type, content] = files[path]
    response.writeHead(200, { 'Content-Type': type, 'Cache-Control': 'no-store' })
    return response.end(method === 'GET' ? content : undefined)
  }

  const found = find(method, path)
  if (!found) {
    throw new Refusal(404, 'The requested URL was not found on the server.', notAbout)
  }
  if (path.startsWith('/v1/')) {
    const key = keyOf(request.headers.authorization)
    if (key?.id.startsWith('rzp_live_')) throw new Refusal(401, 'The stand-in for Razorpay never takes a live key', notAbout)
    if (key?.id !== settings.keyId || key?.secret !== settings.keySecret) {
      throw new Refusal(401, 'Authentication failed', notAbout)
    }
  }
  let body = {}
  if (raw.length > 0) {
    try {
      body = JSON.parse(raw)
    } catch {
      throw new Refusal(400, 'The request body is not JSON', notAbout)
    }
    if (body === null || typeof body !== 'object' || Array.isArray(body)) {
      throw new Refusal(400, 'The request body is not a JSON object', notAbout)
    }
  }
  const query = Object.fromEntries(url.searchParams)
  const result = await found.handle({ ...found.values, body, raw, query, headers: request.headers })
  const [status, value] = Array.isArray(result) && typeof result[0] === 'number' ? result : [200, result]
  answer(response, status, value, path)
}

const server = createServer((request, response) => {
  const path = new URL(request.url, 'http://stand-in').pathname
  handle(request, response)
    .catch((problem) => {
      if (problem instanceof Refusal) return answer(response, problem.status, problem.body, path)
      console.error(problem)
      const [code, description] = FAILING[500]
      answer(response, 500, new Refusal(500, description, { code, ...notAbout }).body, path)
    })
    // Never what was asked or answered: it can hold an email address.
    .finally(() => console.log(`${request.method} ${path} ${response.headersSent ? response.statusCode : 'no answer'}`))
})

server.listen(settings.port, () => {
  console.log(`The stand-in for Razorpay listens on port ${settings.port}, with the key id ${settings.keyId}.`)
})

// Docker stops a program by asking it to, and waits 10 seconds before it forces it. Nothing here is kept.
for (const signal of ['SIGTERM', 'SIGINT']) process.on(signal, () => process.exit(0))
