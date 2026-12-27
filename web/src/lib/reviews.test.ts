import { beforeEach, describe, expect, it, vi } from 'vitest'
import { GALAXY } from '@/test/product'
import { THREE } from '@/test/reviews'

let sent: { request: Request; next: unknown }[]
let answer: () => Response

beforeEach(() => {
  vi.resetModules()
  vi.stubEnv('API_INTERNAL_URL', 'http://api:8080')
  sent = []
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
