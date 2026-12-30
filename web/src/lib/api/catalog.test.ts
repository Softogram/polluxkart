import { beforeEach, describe, expect, it, vi } from 'vitest'

let sent: { request: Request; next: unknown }[]

beforeEach(() => {
  vi.resetModules()
  vi.stubEnv('API_INTERNAL_URL', 'http://api:8080')
  sent = []
  vi.stubGlobal('fetch', (request: Request, init: { next: unknown }) => {
    sent.push({ request, next: init.next })
    return Promise.resolve(Response.json({ status: 'UP' }))
  })
})

describe('catalogApi', () => {
  it('reads the catalog without knowing who asks', async () => {
    const { catalogApi } = await import('./catalog')

    await catalogApi('home').GET('/api/v1/health')
    await catalogApi('home').GET('/api/v1/health', { headers: { Cookie: '__Host-session=secret' } })

    expect(sent).toHaveLength(2)
    for (const { request } of sent) {
      expect(request.url).toBe('http://api:8080/api/v1/health')
      expect(Object.fromEntries(request.headers)).toEqual({})
    }
  })

  it('keeps the answer until a change is reported, or for five minutes', async () => {
    const { catalogApi } = await import('./catalog')

    await catalogApi('product:galaxy-a56', 'brand:samsung').GET('/api/v1/health')

    expect(sent[0]?.next).toEqual({
      tags: ['product:galaxy-a56', 'brand:samsung'],
      revalidate: 300,
    })
  })

  // The API reads two values of one filter from two parameters. A comma belongs to the value.
  it('writes filters as the API reads them', async () => {
    const { catalogApi } = await import('./catalog')

    await catalogApi('category:phones').GET('/api/v1/categories/{slug}/products', {
      params: {
        path: { slug: 'phones' },
        query: {
          brand: ['samsung', 'oneplus'],
          spec: ['colour:Green, matte', 'storage:128 GB'],
          country: [],
          maxPricePaise: 2_000_000,
          sort: 'price_asc',
          page: undefined,
        },
      },
    })

    const address = new URL(sent[0]!.request.url)
    expect(address.pathname).toBe('/api/v1/categories/phones/products')
    expect([...address.searchParams]).toEqual([
      ['brand', 'samsung'],
      ['brand', 'oneplus'],
      ['spec', 'colour:Green, matte'],
      ['spec', 'storage:128 GB'],
      ['maxPricePaise', '2000000'],
      ['sort', 'price_asc'],
    ])
  })
})

describe('isTag', () => {
  it.each([
    'home',
    'search',
    'products',
    'seller',
    'news-bar',
    'product:galaxy-a56-5g',
    'category:phones',
    'brand:samsung',
  ])('knows %s', async (tag) => {
    const { isTag } = await import('./catalog')

    expect(isTag(tag)).toBe(true)
  })

  it.each([
    'everything',
    'product:',
    'product:Galaxy',
    'product:a--b',
    'product:-a',
    'product:a b',
    'product:a\n',
    'orders:1',
    'seller:pk',
    'sellers',
    'news',
    'news-bar:1',
    `product:${'a'.repeat(249)}`,
    '',
    null,
    7,
  ])('refuses %j', async (tag) => {
    const { isTag } = await import('./catalog')

    expect(isTag(tag)).toBe(false)
  })
})
