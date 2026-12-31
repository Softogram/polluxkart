import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { put } from './shopper'
import { expect, test } from './shop'

const CATALOG = '/api/v1/admin/catalog'
const LIMIT = '/api/v1/admin/inventory/low-stock-limit'

/** Through the API, so that each run begins with the limit that the shop begins with. */
async function setLimit(page: Page, units: number) {
  const { version } = (await (await page.request.get(LIMIT)).json()) as { version: number }
  await put(page, `${LIMIT}?version=${version}`, { units })
}

/** Switches off the version of a product that has this choice. */
async function switchOff(page: Page, product: string, choice: string) {
  const read = async () =>
    (await (await page.request.get(`${CATALOG}/products/${product}`)).json()) as {
      version: number
      skus: { id: string; code: string; mrpPaise: number; pricePaise: number; options: object }[]
    }
  const { version, skus } = await read()
  const { id, code, mrpPaise, pricePaise, options } = skus.find((sku) =>
    Object.values(sku.options).includes(choice),
  )!
  await put(page, `${CATALOG}/products/${product}/skus/${id}?version=${version}`, {
    ...{ code, mrpPaise, pricePaise, weightGrams: null, active: false, options },
  })
}

test('an admin sees what was never received as out of stock, receives it up to the limit and above, and moves the limit', async ({
  page,
  look,
  browserName,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  await becomeAdmin(page)
  await setLimit(page, 3)
  const category = await add(page, 'categories', { name: `Phones ${own}` })
  const colour = await add(page, `categories/${category}/fields`, {
    ...{ kind: 'CHOICE', label: 'Colour', group: 'Body', unit: null },
    ...{ choices: ['Black', 'Blue', 'Green'], filterable: true, comparable: true, variant: true },
  })
  const brand = { id: await add(page, 'brands', { name: `Samsung ${own}` }) }
  // Its name comes before those of the other tests, which are out of stock too.
  const name = `0 Low ${own}`
  const phone = await sell(page, {
    name,
    modelNumber: `L-${own}`,
    category: { id: category },
    brand,
    pricePaise: 999_900,
    versions: ['Black', 'Blue', 'Green'].map((choice) => ({ options: { [colour]: choice } })),
  })
  await switchOff(page, phone.id, 'Green')
  const gone = await sell(page, {
    name: `0 Gone ${own}`,
    modelNumber: `G-${own}`,
    category: { id: category },
    brand,
    pricePaise: 999_900,
    versions: [{ options: { [colour]: 'Black' } }],
  })
  await gone.stopSelling()

  const black = page.getByRole('row', { name: new RegExp(`^${name} \\(Black\\)`) })
  const rows = page.getByRole('row')

  // From the start of the admin area, by keyboard.
  await page.goto('/admin')
  await goByKeyboard(
    page.getByRole('main').getByRole('link', { name: /(version runs|versions run) low$/ }),
    browserName,
  )
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Low stock')
  // At the top: whatever stands above it is out of stock too, such as what other tests left behind.
  await expect(black).toContainText('Out of stock')
  const texts = await rows.allTextContents()
  const place = texts.findIndex((text) => text.startsWith(`${name} (Black)`))
  expect(texts.slice(1, place).filter((text) => !text.endsWith('Out of stock'))).toEqual([])
  expect(texts[place + 1]).toContain(`${name} (Blue)`)
  await expect(page.getByText(`${name} (Green)`)).toHaveCount(0)
  await expect(page.getByText(`0 Gone ${own}`)).toHaveCount(0)
  await look()

  // Exactly at the limit, it is still low.
  await black.getByRole('link').click()
  await expect(page.getByRole('heading', { level: 1 })).toContainText(`Stock of ${name} (Black`)
  const status = page.getByRole('region', { name: 'Receive' }).getByRole('status')
  const numbers = page.getByRole('definition')
  await page.getByLabel('How many arrived').fill('3')
  await page.getByRole('button', { name: 'Receive' }).click()
  await expect(status).toHaveText('3 units received. 3 in the shop now.')
  // As somebody would: the page shows the new numbers before they go on.
  await expect(numbers).toHaveText(['3', '0', '3'])
  // Fewest first, more than 50 versions that are out of stock can stand above it, such as those of the
  // other tests. By name, its name comes first.
  await page.goto('/admin/low-stock?sort=name')
  await expect(black).toContainText('3 in the shop')
  await expect(black).toContainText('Low')
  await expect(black).not.toContainText('Out of stock')

  // One unit above it, it is gone.
  await black.getByRole('link').click()
  await page.getByLabel('How many arrived').fill('1')
  await page.getByRole('button', { name: 'Receive' }).click()
  await expect(status).toHaveText('1 unit received. 4 in the shop now.')
  await expect(numbers).toHaveText(['4', '0', '4'])
  await page.goto('/admin/low-stock?sort=name')
  await expect(page.getByRole('row', { name: new RegExp(`^${name} \\(Blue\\)`) })).toBeVisible()
  await expect(black).toHaveCount(0)
  await look()

  // A higher limit lists it again at once, and the old one takes it away again.
  const limit = page.getByRole('region', { name: 'When a version runs low' })
  await limit.getByLabel('Runs low at').fill('4')
  await limit.getByRole('button', { name: 'Save' }).click()
  await expect(limit.getByRole('status')).toHaveText(
    'Saved. A version runs low when 4 or fewer can still be sold.',
  )
  await expect(black).toContainText('Low')
  await expect(limit.getByLabel('Runs low at')).toHaveValue('4')
  await look()
  await limit.getByLabel('Runs low at').fill('3')
  await limit.getByRole('button', { name: 'Save' }).click()
  await expect(black).toHaveCount(0)

  // Taken off sale, it leaves the list, so that the next run begins with an empty top.
  await phone.stopSelling()
  await page.reload()
  await expect(page.getByText(`${name} (Blue)`)).toHaveCount(0)
})
