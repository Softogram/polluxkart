import { beforeEach, describe, expect, it, vi } from 'vitest'
import { GALAXY } from '@/test/product'
import { PHONE, phones } from '@/test/product-list'
import { NO_SUMMARIES, THREE, twelveFor } from '@/test/reviews'

const VISITOR = { Cookie: 'a=1', 'X-Forwarded-For': '203.0.113.7', 'X-Request-Id': 'visit-1' }
let readsVisitor: () => Promise<Headers>
vi.mock('next/headers', () => ({ headers: () => readsVisitor() }))

let sent: { request: Request; next: unknown }[]
let answer: () => Response

beforeEach(() => {
  vi.resetModules()
  vi.stubEnv('API_INTERNAL_URL', 'http://api:8080')
  sent = []
  readsVisitor = () => Promise.resolve(new Headers(VISITOR))
  answer = () => Response.json(THREE)
  vi.stubGlobal('fetch', (request: Request, init: { next: unknown }) => {
    sent.push({ request, next: init.next })
    return Promise.resolve(answer())
  })
})

describe('the reviews of a product', () => {
  // W9: the same for everybody, kept with the page, and asked anew when the API names its tag.
  it('are kept under the tag of the product, without knowing who asks', async () => {
    const { reviewsOf } = await import('./reviews')

    expect(await reviewsOf(GALAXY)).toEqual(THREE)

    const [{ request, next }] = sent as [(typeof sent)[0]]
    expect(request.url).toBe(`http://api:8080/api/v1/reviews?product=${GALAXY.id}`)
    expect(Object.fromEntries(request.headers)).toEqual({})
    expect(next).toEqual({ tags: ['product:samsung-galaxy-a56'], revalidate: 300 })
  })

  it('are nothing when the API cannot answer, so the page opens anyway', async () => {
    answer = () => Response.json({ code: 'internal_error', status: 500 }, { status: 500 })
    const { reviewsOf } = await import('./reviews')

    expect(await reviewsOf(GALAXY)).toBeUndefined()
  })
})

/** The rows R1 to R6 of docs/design/test/issue-396-stars-on-cards.md. */
describe('the stars of a list', () => {
  const SUMMARIES = 'http://api:8080/api/v1/reviews/summaries'

  it('are asked in one question for a hundred products, and kept under the tag of each', async () => {
    answer = () => Response.json(NO_SUMMARIES)
    const { ratingsOf } = await import('./reviews')
    const hundred = phones(100)

    await ratingsOf(hundred, { isKept: true })

    expect(sent).toHaveLength(1)
    const [{ request, next }] = sent as [(typeof sent)[0]]
    const asked = new URL(request.url)
    expect(asked.origin + asked.pathname).toBe(SUMMARIES)
    expect(asked.searchParams.getAll('product')).toEqual(hundred.map(({ id }) => id))
    // Next.js keeps up to 128 tags of one answer, and the API answers for up to 100 products.
    expect(next).toEqual({ tags: hundred.map(({ slug }) => `product:${slug}`), revalidate: 300 })
    expect(Object.fromEntries(request.headers)).toEqual({})
  })

  it('are by the id of the product, and a product without a published review is not there', async () => {
    const [plain] = phones(1)
    answer = () => Response.json(twelveFor(PHONE))
    const { ratingsOf } = await import('./reviews')

    const ratings = await ratingsOf([plain!, PHONE], { isKept: true })

    expect([...ratings]).toEqual([[PHONE.id, { count: 12, averageTenths: 43 }]])
  })

  it('are asked anew when the list is not kept, for the visitor but without their cookie', async () => {
    answer = () => Response.json(twelveFor(PHONE))
    const { ratingsOf } = await import('./reviews')

    const ratings = await ratingsOf([PHONE], { isKept: false })

    expect(ratings.get(PHONE.id)).toEqual({ count: 12, averageTenths: 43 })
    const [{ request, next }] = sent as [(typeof sent)[0]]
    expect(request.url).toBe(`${SUMMARIES}?product=${PHONE.id}`)
    expect(request.cache).toBe('no-store')
    expect(next).toBeUndefined()
    expect(Object.fromEntries(request.headers)).toEqual({
      'x-forwarded-for': '203.0.113.7',
      'x-request-id': 'visit-1',
    })
  })

  it('need no question for an empty list', async () => {
    const { ratingsOf } = await import('./reviews')

    expect(await ratingsOf([], { isKept: true })).toEqual(new Map())
    expect(await ratingsOf([], { isKept: false })).toEqual(new Map())
    expect(sent).toEqual([])
  })

  it.each([true, false])(
    'are none when the API cannot answer, so the list opens anyway (kept: %s)',
    async (isKept) => {
      answer = () => Response.json({ code: 'internal_error', status: 500 }, { status: 500 })
      const { ratingsOf } = await import('./reviews')

      expect(await ratingsOf([PHONE], { isKept })).toEqual(new Map())
    },
  )

  // Next.js throws to steer how a page is built, for example while it builds the website without visitors.
  it('pass on what is not about the API', async () => {
    const steering = new Error('Dynamic server usage')
    readsVisitor = () => Promise.reject(steering)
    const { ratingsOf } = await import('./reviews')

    await expect(ratingsOf([PHONE], { isKept: false })).rejects.toBe(steering)
    expect(sent).toEqual([])
  })
})
