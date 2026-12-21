import { randomUUID } from 'node:crypto'
import type { Page } from '@playwright/test'
import { painted } from './painter'
import { post, put } from './shopper'

const CATALOG = '/api/v1/admin/catalog'

/** Letters that no other test has, because the shop keeps its products between two runs. */
export const ownLetters = () =>
  randomUUID()
    .slice(0, 8)
    .replace(/[0-9]/g, (digit) => 'ghijklmnop'[Number(digit)]!)

/** The id of a new brand or category, or of anything else in the catalog. The browser must be signed in as an admin. */
export async function add(page: Page, what: string, data: object): Promise<string> {
  const answer = await post(page, `${CATALOG}/${what}`, data)
  return ((await answer.json()) as { id: string }).id
}

interface Wanted {
  name: string
  modelNumber: string
  /** The name of a new one, or the id of one that is there. The same for the brand. */
  category: string | { id: string }
  brand: string | { id: string }
  /** Of its first version. */
  pricePaise: number
  countryOfOrigin?: string
  description?: string
  /** Each with the id of its field. */
  specifications?: ({ field: string } & (
    { text: string } | { number: number } | { yesNo: boolean }
  ))[]
  /** The choices of each version, by the id of the field. One without any, when nothing is said. */
  versions?: { options: Record<string, string>; pricePaise?: number }[]
  /** What is to be seen on each. With the id of a field, only the versions with this choice have it. */
  pictures?: { alt: string; field?: string; value?: string }[]
}

/** Puts a product on sale. The browser must be signed in as an admin. Returns ways to change it. */
export async function sell(page: Page, wanted: Wanted) {
  const { name, modelNumber, category, brand, countryOfOrigin = 'IN', specifications = [] } = wanted
  const { versions = [{ options: {} }] } = wanted
  const { pictures = [{ alt: `${name} from the front` }] } = wanted
  const idOf = (what: string, one: string | { id: string }) =>
    typeof one === 'string' ? add(page, what, { name: one }) : one.id
  const id = await add(page, 'products', {
    name,
    modelNumber,
    category: await idOf('categories', category),
    brand: await idOf('brands', brand),
    hsnCode: '8517',
    gstRateBps: 1800,
    countryOfOrigin,
    maker: 'Acme, 1 Example Road, Pune 411001',
    description: wanted.description,
  })
  const read = async () => {
    const product = await page.request.get(`${CATALOG}/products/${id}`)
    return (await product.json()) as { version: number; skus: { id: string }[] }
  }
  const change = async (what: string) =>
    `${CATALOG}/products/${id}/${what}?version=${(await read()).version}`
  const skus = versions.map(({ options, pricePaise = wanted.pricePaise }) => ({
    code: randomUUID().toUpperCase(),
    mrpPaise: 1_299_900,
    pricePaise,
    active: true,
    options,
  }))
  for (const sku of skus) await post(page, await change('skus'), sku)
  await put(page, await change('specifications'), { items: specifications })
  const items = []
  for (const [place, picture] of pictures.entries()) {
    // Each is a little wider, because the shop keeps two that are the same only once.
    const photo = await painted(page, 'image/jpeg', 800 + place, 600)
    const upload = await post(page, '/api/v1/admin/media/pictures', photo, 'image/jpeg')
    const { id } = (await upload.json()) as { id: string }
    items.push({ ...picture, picture: id })
  }
  await put(page, await change('pictures'), { items })
  await post(page, await change('publish'))
  return {
    id,
    /** Of its first version. */
    changePrice: async (pricePaise: number) => {
      const [sku] = (await read()).skus
      await put(page, await change(`skus/${sku!.id}`), { ...skus[0], pricePaise })
    },
    stopSelling: async () => void (await post(page, await change('archive'))),
  }
}

/**
 * Fills a new category, "Earbuds" inside "Audio", with products of two brands and from two countries. The
 * cheapest is the oldest. Returns the letters that stand in all their names, and the id of one brand.
 */
export async function fillEarbuds(page: Page, many: number) {
  const own = ownLetters()
  const parent = await add(page, 'categories', { name: `Audio ${own}` })
  const category = { id: await add(page, 'categories', { name: `Earbuds ${own}`, parent }) }
  const waterproof = await add(page, `categories/${category.id}/fields`, {
    ...{ kind: 'YES_NO', label: 'Waterproof', group: 'Body', unit: null, choices: [] },
    ...{ filterable: true, comparable: true, variant: false },
  })
  const zorvex = { id: await add(page, 'brands', { name: `Zorvex ${own}` }) }
  const quilpo = { id: await add(page, 'brands', { name: `Quilpo ${own}` }) }
  for (let number = 1; number <= many; number++) {
    await sell(page, {
      name: `Buds ${number} ${own}`,
      modelNumber: `B${number}-${own}`,
      category,
      brand: number % 2 === 0 ? zorvex : quilpo,
      pricePaise: number * 10_000,
      countryOfOrigin: number % 3 === 0 ? 'CN' : 'IN',
      specifications: [{ field: waterproof, yesNo: number % 4 === 0 }],
    })
  }
  return { own, quilpo: quilpo.id }
}
