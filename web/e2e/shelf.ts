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

interface Wanted {
  name: string
  modelNumber: string
  category: string
  brand: string
  pricePaise: number
}

/**
 * Puts a product with one version and one picture on sale, in a new category and of a new brand. The
 * browser must be signed in as an admin.
 */
export async function sell(page: Page, wanted: Wanted): Promise<void> {
  const add = async (what: string, data: object) =>
    ((await (await post(page, `${CATALOG}/${what}`, data)).json()) as { id: string }).id
  const id = await add('products', {
    name: wanted.name,
    modelNumber: wanted.modelNumber,
    category: await add('categories', { name: wanted.category }),
    brand: await add('brands', { name: wanted.brand }),
    hsnCode: '8517',
    gstRateBps: 1800,
    countryOfOrigin: 'IN',
    maker: 'Acme, 1 Example Road, Pune 411001',
  })
  const change = async (what: string) => {
    const product = await page.request.get(`${CATALOG}/products/${id}`)
    const { version } = (await product.json()) as { version: number }
    return `${CATALOG}/products/${id}/${what}?version=${version}`
  }
  await post(page, await change('skus'), {
    code: randomUUID().toUpperCase(),
    mrpPaise: 1_299_900,
    pricePaise: wanted.pricePaise,
    active: true,
    options: {},
  })
  const photo = await painted(page, 'image/jpeg', 800, 600)
  const upload = await post(page, '/api/v1/admin/media/pictures', photo, 'image/jpeg')
  const { id: picture } = (await upload.json()) as { id: string }
  await put(page, await change('pictures'), {
    items: [{ picture, alt: `${wanted.name} from the front` }],
  })
  await post(page, await change('publish'))
}
