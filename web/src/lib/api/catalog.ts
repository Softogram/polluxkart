import 'server-only'
import createClient, { type Client } from 'openapi-fetch'
import type { paths } from './schema'
import { sendWithin } from './send'

/** What an answer is about. When that changes, our API names it and the website asks again. */
export type Tag =
  | 'home'
  | 'search'
  // Every product, for what their pages share, such as the name of a brand.
  | 'products'
  // Who sells, in the footer of every page (#171).
  | 'seller'
  // The sentence above the header of every page (#438).
  | 'news-bar'
  | `${'product' | 'category' | 'brand'}:${string}`

/**
 * For pages that everyone sees. The answer is kept and shown to all visitors, so the API never
 * hears who is asking. Name everything that the answer shows:
 * catalogApi('category:phones').GET(...)
 */
export function catalogApi(...tags: [Tag, ...Tag[]]): Pick<Client<paths>, 'GET'> {
  const client = createClient<paths>({
    baseUrl: process.env.API_INTERNAL_URL,
    // Five minutes are for the case that news of a change got lost. Only good answers are kept.
    fetch: sendWithin(10_000, { next: { tags, revalidate: 300 } }),
  })
  client.use({
    onRequest({ request }) {
      for (const name of ['Cookie', 'Authorization']) request.headers.delete(name)
    },
  })
  return client
}

/** The last part is the product's, category's or brand's part of its address. */
export function isTag(text: unknown): text is Tag {
  return (
    typeof text === 'string' &&
    text.length <= 256 && // Next.js ignores longer ones.
    /^(home|search|products|seller|news-bar|(product|category|brand):[a-z0-9]+(-[a-z0-9]+)*)$/.test(
      text,
    )
  )
}
