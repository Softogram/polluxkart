import 'server-only'
import createClient, { type Client } from 'openapi-fetch'
import type { paths } from './schema'
import { sendWithin } from './send'

/** For pages that are kept and shown to everyone. It never tells the API who is asking. */
export const catalogApi: Pick<Client<paths>, 'GET'> = anonymousClient()

function anonymousClient() {
  const client = createClient<paths>({
    baseUrl: process.env.API_INTERNAL_URL,
    fetch: sendWithin(10_000),
  })
  client.use({
    onRequest({ request }) {
      for (const name of ['Cookie', 'Authorization']) request.headers.delete(name)
    },
  })
  return client
}
