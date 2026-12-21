import { expect, it, vi } from 'vitest'
import type { components } from '@/lib/api/schema'
import { standInApi } from '@/test/api'
import { MOST_LOOKED_AT, readLowStock } from './read'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))

type OnSale = components['schemas']['SkuAdminOnSale']
type Numbers = components['schemas']['StockAdminView']

const ON_SALE = '/api/v1/admin/catalog/skus/on-sale'
const STOCK = '/api/v1/admin/inventory/stock'
const LIMIT = '/api/v1/admin/inventory/low-stock-limit'

/** Versions s1, s2, ... in the order of catalog, as catalog gives them: up to 100 after the cursor. */
function shopWith(count: number, numbersOf: (sku: string) => Omit<Numbers, 'sku'>, limit = 3) {
  const api = standInApi()
  const versions: OnSale[] = Array.from({ length: count }, (_, index) => ({
    sku: `s${index + 1}`,
    code: `CODE-${index + 1}`,
    product: 'p1',
    productName: 'Galaxy A56',
    choices: '',
  }))
  api.answers('get', LIMIT, { units: limit, version: 4 })
  api.answers('get', ON_SALE, (asked) => {
    const after = asked.get('cursor')
    const start = after === null ? 0 : versions.findIndex(({ sku }) => sku === after) + 1
    const size = Number(asked.get('size'))
    const items = versions.slice(start, start + size)
    return { items, nextCursor: start + size < count ? items.at(-1)!.sku : null }
  })
  api.answers('get', STOCK, (asked) => ({
    items: asked.getAll('sku').map((sku) => ({ sku, ...numbersOf(sku) })),
  }))
  return api
}

const numbers = (onHand: number, reserved = 0) => ({
  onHand,
  reserved,
  available: onHand - reserved,
})

it('keeps what is at the limit or below, and leaves out one unit above it', async () => {
  const stock: Record<string, Omit<Numbers, 'sku'>> = {
    s1: numbers(0),
    s2: numbers(3),
    s3: numbers(4),
    s4: numbers(6, 4),
  }
  shopWith(4, (sku) => stock[sku]!)

  const found = await readLowStock()

  expect(found.limit).toEqual({ units: 3, version: 4 })
  expect(found.low.map(({ sku, available }) => [sku, available])).toEqual([
    ['s1', 0],
    ['s2', 3],
    ['s4', 2],
  ])
  expect(found.low.at(-1)).toEqual({
    sku: 's4',
    code: 'CODE-4',
    product: 'p1',
    productName: 'Galaxy A56',
    choices: '',
    onHand: 6,
    reserved: 4,
    available: 2,
  })
  expect(found).toMatchObject({ looked: 4, isCut: false })
})

it('looks at every version on sale, part after part, and misses none', async () => {
  const api = shopWith(250, (sku) => numbers(sku === 's250' || sku === 's101' ? 1 : 10))

  const found = await readLowStock()

  expect(found.low.map(({ sku }) => sku)).toEqual(['s101', 's250'])
  expect(found).toMatchObject({ looked: 250, isCut: false })
  // The numbers of each part in one question, as many as catalog gave.
  const stockCalls = api.calls.filter((call) => call.startsWith(`GET ${STOCK}`))
  expect(
    stockCalls.map((call) => new URL(call.slice(4), 'http://x').searchParams.getAll('sku').length),
  ).toEqual([100, 100, 50])
})

it('asks two questions for each hundred versions, and one for the limit', async () => {
  const callsFor = async (count: number) => {
    const api = shopWith(count, () => numbers(10))
    await readLowStock()
    return api.calls.length
  }

  expect(await callsFor(1)).toBe(3)
  expect(await callsFor(100)).toBe(3)
  expect(await callsFor(101)).toBe(5)
  expect(await callsFor(1000)).toBe(21)
})

it('stops after the most it looks at, and says that it stopped', async () => {
  const api = shopWith(MOST_LOOKED_AT + 1, (sku) =>
    numbers(sku === `s${MOST_LOOKED_AT + 1}` ? 0 : 10),
  )

  const found = await readLowStock()

  expect(found).toMatchObject({ looked: MOST_LOOKED_AT, isCut: true, low: [] })
  expect(api.calls).toHaveLength(1 + 2 * (MOST_LOOKED_AT / 100))
})

it('says nothing was cut when the last part is full', async () => {
  shopWith(MOST_LOOKED_AT, () => numbers(10))

  expect(await readLowStock()).toMatchObject({ looked: MOST_LOOKED_AT, isCut: false })
})

it('has nothing to look at in a shop with nothing on sale', async () => {
  const api = shopWith(0, () => numbers(10))

  expect(await readLowStock()).toMatchObject({ looked: 0, isCut: false, low: [] })
  // No question about the numbers of no versions.
  expect(api.calls.filter((call) => call.startsWith(`GET ${STOCK}`))).toEqual([])
})

it('fails loudly when inventory leaves out a version, rather than leaving it off the list', async () => {
  const api = shopWith(2, () => numbers(0))
  api.answers('get', STOCK, { items: [{ sku: 's1', ...numbers(0) }] })

  await expect(readLowStock()).rejects.toThrow('inventory gave no numbers for s2')
})

it('fails when catalog fails, so that the page shows its error', async () => {
  const api = shopWith(2, () => numbers(0))
  api.refuses('get', ON_SALE, 'service_unavailable', 503)

  await expect(readLowStock()).rejects.toMatchObject({ code: 'service_unavailable' })
})
