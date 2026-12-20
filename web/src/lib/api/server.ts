import 'server-only'
import { headers } from 'next/headers'
import createClient, { type Client } from 'openapi-fetch'
import type { paths } from './schema'
import { sendWithin } from './send'

/**
 * For pages that belong to one visitor, such as the account. Using it makes a page render anew for
 * every request. It only reads: changes go through the browser client.
 */
export const serverApi: Pick<Client<paths>, 'GET'> = visitorClient()

function visitorClient() {
  const client = createClient<paths>({
    baseUrl: process.env.API_INTERNAL_URL,
    cache: 'no-store',
    fetch: sendWithin(10_000),
  })
  client.use({
    async onRequest({ request }) {
      const visitor = await headers()
      request.headers.set('X-Request-Id', visitor.get('X-Request-Id') ?? crypto.randomUUID())
      // Without the address, the API would take every visitor for our own server.
      for (const name of ['Cookie', 'X-Forwarded-For']) {
        const value = visitor.get(name)
        if (value) request.headers.set(name, value)
      }
    },
  })
  return client
}
