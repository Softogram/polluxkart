import 'server-only'
import { headers } from 'next/headers'
import createClient, { type Client } from 'openapi-fetch'
import type { paths } from './schema'
import { sendWithin } from './send'

/**
 * For an answer that is the same for everybody but changes too often to be kept, such as whether a version is
 * in stock: liveApi.GET('/api/v1/availability', ...). It is asked anew for every page and never kept.
 *
 * It never sends a cookie, so the answer cannot belong to one visitor, and a page that uses it stays a page for
 * everybody. It passes on the visitor's address, so the API limits a flood of pages as it limits a flood of
 * anything else, and the request id, so both logs speak of the same visit.
 */
export const liveApi: Pick<Client<paths>, 'GET'> = liveClient()

function liveClient() {
  const client = createClient<paths>({
    baseUrl: process.env.API_INTERNAL_URL,
    cache: 'no-store',
    // A page that waits for the stock waits for nothing else, so it gives up sooner than other calls.
    fetch: sendWithin(3_000),
  })
  client.use({
    async onRequest({ request }) {
      const visitor = await headers()
      request.headers.set('X-Request-Id', visitor.get('X-Request-Id') ?? crypto.randomUUID())
      const address = visitor.get('X-Forwarded-For')
      if (address) request.headers.set('X-Forwarded-For', address)
      for (const name of ['Cookie', 'Authorization']) request.headers.delete(name)
    },
  })
  return client
}
