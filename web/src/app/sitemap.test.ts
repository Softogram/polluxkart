import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import { standInApi } from '@/test/api'
import sitemap from './sitemap'

vi.mock('next/server', async (original) => ({
  ...(await original<object>()),
  connection: () => Promise.resolve(),
}))

beforeEach(() => void vi.stubEnv('SITE_PUBLIC_URL', 'https://shop.test'))
afterEach(() => {
  vi.unstubAllEnvs()
  vi.restoreAllMocks()
})

const ADDRESSES = '/api/v1/product-addresses'

/** A shop with so many products. The API gives at most a thousand at once. */
function shopWith(products: number) {
  const api = standInApi()
  api.answers('get', '/api/v1/categories', {
    items: [
      {
        slug: 'audio',
        name: 'Audio',
        icon: null,
        picture: null,
        products: 1,
        inside: [{ slug: 'earbuds', name: 'Earbuds', products: 1 }],
      },
      { slug: 'cables', name: 'Cables', icon: null, picture: null, products: 1, inside: [] },
    ],
  })
  api.answers('get', '/api/v1/brands', { items: [{ slug: 'boat', name: 'boAt' }] })
  api.answers('get', ADDRESSES, (asked) => {
    const begin = Number(asked.get('cursor')?.slice(1) ?? 0)
    const end = Math.min(begin + 1000, products)
    const items = Array.from({ length: end - begin }, (_, place) => `p${begin + place + 1}`)
    return { items, nextCursor: end < products ? `p${end}` : null }
  })
  return api
}

const pathsIn = async () => (await sitemap()).map(({ url }) => url.replace(/^https:..[^/]+/, ''))

describe('the list for search engines', () => {
  it('has every category, also those inside another one, every brand and every product', async () => {
    shopWith(2)

    expect(await sitemap()).toEqual(
      ['', 'about', 'c/audio', 'c/earbuds', 'c/cables', 'brands/boat', 'p/p1', 'p/p2'].map(
        (page) => ({ url: `https://shop.test/${page}` }),
      ),
    )
  })

  it('names the copy of the shop that it belongs to', async () => {
    vi.stubEnv('SITE_PUBLIC_URL', 'https://staging.shop.test')
    shopWith(1)

    const hosts = (await sitemap()).map(({ url }) => new URL(url).host)
    expect(new Set(hosts)).toEqual(new Set(['staging.shop.test']))
  })

  it('asks for one part of the products after another', async () => {
    const api = shopWith(2500)

    const products = (await pathsIn()).filter((path) => path.startsWith('/p/'))

    expect(new Set(products).size).toBe(2500)
    expect(api.calls).toEqual([
      'GET /api/v1/categories',
      'GET /api/v1/brands',
      `GET ${ADDRESSES}`,
      `GET ${ADDRESSES}?cursor=p1000`,
      `GET ${ADDRESSES}?cursor=p2000`,
    ])
  })

  it('has only our own pages when nothing is on sale', async () => {
    const api = standInApi()
    api.answers('get', '/api/v1/categories', { items: [] })
    api.answers('get', '/api/v1/brands', { items: [] })
    api.answers('get', ADDRESSES, { items: [], nextCursor: null })

    expect(await pathsIn()).toEqual(['/', '/about'])
  })

  it.each(['/api/v1/categories', '/api/v1/brands', ADDRESSES] as const)(
    'is not there when %s fails, because half of it would say that the rest is gone',
    async (address) => {
      shopWith(2).refuses('get', address, 'internal_error', 500)

      await expect(sitemap()).rejects.toThrow(ApiError)
    },
  )

  it('tells us long before it is full', async () => {
    const complaints = vi.spyOn(console, 'error').mockImplementation(() => undefined)
    shopWith(39_000)
    await sitemap()
    expect(complaints).not.toHaveBeenCalled()

    shopWith(40_000)
    expect(await sitemap()).toHaveLength(40_006)
    expect(complaints).toHaveBeenCalledWith(expect.stringContaining('40006 addresses'))
  })

  it('never has more than search engines take', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined)
    shopWith(50_500)

    expect(await sitemap()).toHaveLength(50_000)
  })
})
