import { createHash, timingSafeEqual } from 'node:crypto'
import { revalidateTag } from 'next/cache'
import { isTag, type Tag } from '@/lib/api/catalog'

/**
 * Our API calls this after a change in the catalog: {"tags": ["product:galaxy-a56", "home"]}.
 * The next visitor then waits for a fresh answer, and nobody sees an old price.
 */
export async function POST(request: Request) {
  if (!isOurApi(request)) return new Response(null, { status: 401 })

  const tags = tagsIn(await request.json().catch(() => null))
  if (!tags) return new Response(null, { status: 400 })

  for (const tag of tags) revalidateTag(tag, { expire: 0 })
  return new Response(null, { status: 204 })
}

function isOurApi(request: Request): boolean {
  // Comparing the secrets letter by letter would take longer the more of it a caller guessed.
  const digest = (text: string) => createHash('sha256').update(text).digest()
  return timingSafeEqual(
    digest(request.headers.get('Authorization') ?? ''),
    digest(`Bearer ${process.env.REVALIDATE_SECRET}`),
  )
}

function tagsIn(body: unknown): Tag[] | null {
  const { tags } = (body ?? {}) as { tags?: unknown }
  if (!Array.isArray(tags) || tags.length === 0 || tags.length > 1000) return null
  return tags.every(isTag) ? tags : null
}
