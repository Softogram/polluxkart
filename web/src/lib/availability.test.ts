import { describe, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { BLACK_128, BLACK_256, GALAXY, GREEN_256 } from '@/test/product'
import { isInStock, stockOf } from './availability'

let visitor = () => Promise.resolve(new Headers())
vi.mock('next/headers', () => ({ headers: () => visitor() }))

const AVAILABILITY = '/api/v1/availability'

const withVersions = (how: number) => ({
  ...GALAXY,
  versions: Array.from({ length: how }, (_, number) => ({
    ...GALAXY.versions[0]!,
    id: `version-${number}`,
  })),
})

function stockWhere(outOfStock: string[] = []) {
  const api = standInApi()
  api.answers('get', AVAILABILITY, (asked) => ({
    items: asked.getAll('sku').map((sku) => ({ sku, inStock: !outOfStock.includes(sku) })),
  }))
  return api
}

describe('the stock of a product', () => {
  it('is known for each version by its id', async () => {
    stockWhere([GREEN_256])

    const stock = await stockOf(GALAXY)

    expect([...stock]).toEqual([
      [BLACK_128, true],
      [GREEN_256, false],
      [BLACK_256, true],
    ])
    expect(isInStock(stock, { id: GREEN_256 })).toBe(false)
    expect(isInStock(stock, { id: 'another' })).toBeUndefined()
  })

  // However many versions a product has, the page waits for one answer.
  it.each([1, 2, 20, 100])('takes one question for %i versions', async (how) => {
    const api = stockWhere()

    const stock = await stockOf(withVersions(how))

    expect(api.calls).toHaveLength(1)
    expect(stock.size).toBe(how)
  })

  it('asks for each hundred at the same time, as the API answers no more at once', async () => {
    const api = stockWhere(['version-149'])

    const stock = await stockOf(withVersions(150))

    expect(api.calls).toHaveLength(2)
    expect(
      new URL(api.calls[0]!.split(' ')[1]!, 'http://api').searchParams.getAll('sku'),
    ).toHaveLength(100)
    expect(stock.size).toBe(150)
    expect(isInStock(stock, { id: 'version-149' })).toBe(false)
    expect(isInStock(stock, { id: 'version-0' })).toBe(true)
  })

  it.each([
    ['internal_error', 500],
    ['rate_limited', 429],
    ['validation_failed', 400],
  ] as const)('is unknown when the API refuses (%s)', async (code, status) => {
    standInApi().refuses('get', AVAILABILITY, code, status)

    expect((await stockOf(GALAXY)).size).toBe(0)
  })

  it('is unknown when the API does not answer', async () => {
    standInApi()
    // The stand-in fails every call that it has no answer for, as a network without the API does.
    vi.stubGlobal('fetch', () => Promise.reject(new TypeError('fetch failed')))

    expect((await stockOf(GALAXY)).size).toBe(0)
  })

  // A part that fails makes the whole answer unknown, never half of it in stock.
  it('is unknown when one of two parts fails', async () => {
    const api = standInApi()
    let asked = 0
    api.answers('get', AVAILABILITY, (query) => {
      asked += 1
      if (asked === 2) throw new TypeError('broke off')
      return { items: query.getAll('sku').map((sku) => ({ sku, inStock: true })) }
    })

    expect((await stockOf(withVersions(150))).size).toBe(0)
  })

  // Next.js throws to steer how a page is built, for example while it builds the website without visitors.
  it('lets through what is not about the API', async () => {
    const api = stockWhere()
    visitor = () => Promise.reject(new Error('DYNAMIC_SERVER_USAGE'))

    await expect(stockOf(GALAXY)).rejects.toThrow('DYNAMIC_SERVER_USAGE')
    expect(api.calls).toEqual([])
    visitor = () => Promise.resolve(new Headers())
  })
})
