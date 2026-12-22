import { randomUUID } from 'node:crypto'
import { SHOP_NAME } from '@/lib/shop'
import { becomeAdmin } from './authenticator'
import { painted } from './painter'
import { expect, test } from './shop'
import { post } from './shopper'

test('an admin enters a product and puts it on sale', async ({ page, look }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // The shop keeps its products between two runs.
  const own = randomUUID().slice(0, 8).toUpperCase()
  await becomeAdmin(page)
  const add = async (what: string, data: object) => {
    const answer = await post(page, `/api/v1/admin/catalog/${what}`, data)
    return ((await answer.json()) as { id: string }).id
  }
  const phones = await add('categories', { name: `Phones ${own}` })
  await add('brands', { name: `Acme ${own}` })
  const field = { group: 'General', unit: null, filterable: true, comparable: true }
  await add(`categories/${phones}/fields`, {
    ...field,
    kind: 'CHOICE',
    label: 'Colour',
    choices: ['Black', 'Blue'],
    variant: true,
  })
  await add(`categories/${phones}/fields`, {
    ...field,
    kind: 'YES_NO',
    label: '5G',
    choices: [],
    variant: false,
  })

  await page.goto('/admin/products/new')
  await page.getByLabel('Name').fill('Pocket 5')
  await page.getByLabel('Category').selectOption(`Phones ${own}`)
  await page.getByLabel('Brand').selectOption(`Acme ${own}`)
  await page
    .getByLabel('Description (optional)')
    .fill('A small phone.\n\n- Two cameras\n- <b>5G</b>')
  await page.getByLabel('HSN code').fill('8517')
  await page.getByLabel('GST rate in percent').fill('18')
  await page.getByLabel('Country where it was made').selectOption('India')
  await page.getByLabel('Manufacturer or importer').fill('Acme, 1 Example Road, Pune 411001')
  await page.getByLabel('Pieces in the box').fill('2')
  await look()
  await page.getByRole('button', { name: 'Add the product' }).click()

  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Pocket 5')
  await expect(page.getByText('a version with a price')).toBeVisible()
  await expect(page.getByRole('definition').filter({ hasText: '2 pieces' })).toBeVisible()
  // Nobody can open it before it is on sale.
  const itsPage = page.getByRole('link', { name: `/p/acme-${own.toLowerCase()}-pocket-5` })
  await expect(itsPage).toHaveCount(0)
  await expect(page.getByRole('listitem').filter({ hasText: '<b>5G</b>' })).toBeVisible()
  await look()

  for (const [colour, price] of [
    ['Black', '9999'],
    ['Blue', '10,499'],
  ] as const) {
    await page.getByRole('link', { name: 'Add a version' }).click()
    await page.getByLabel('Colour').selectOption(colour)
    await page.getByLabel('Code').fill(`P5-${own}-${colour}`)
    await page.getByLabel('MRP in rupees').fill('12999')
    await page.getByLabel('Price in rupees').fill(price)
    if (colour === 'Black') await look()
    await page.getByRole('button', { name: 'Add the version' }).click()
    await expect(page.getByRole('link', { name: colour })).toBeVisible()
  }

  await page.getByRole('link', { name: 'Change the specifications' }).click()
  await page.getByLabel('5G').selectOption('Yes')
  await look()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByRole('definition').filter({ hasText: 'Yes' })).toBeVisible()

  await expect(page.getByRole('button', { name: 'Put it on sale' })).toBeDisabled()
  await page.getByRole('link', { name: 'Change the pictures' }).click()
  const photo = await painted(page, 'image/jpeg', 800, 800)
  await page
    .getByLabel('Add pictures')
    .setInputFiles({ name: 'front.jpg', mimeType: 'image/jpeg', buffer: photo })
  await page.getByLabel('What is to be seen on it').fill('Pocket 5 from the front, in blue')
  await page.getByLabel('Versions on it').selectOption('Colour: Blue')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByRole('img', { name: 'Pocket 5 from the front, in blue' })).toBeVisible()

  await page.getByRole('button', { name: 'Put it on sale' }).click()
  await expect(page.getByText('On sale', { exact: true })).toBeVisible()

  await page.getByRole('link', { name: 'Black' }).click()
  await page.getByLabel('Price in rupees').fill('8999')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByText('From ₹9,999 to ₹8,999.')).toBeVisible()
  await look()
  await page.getByRole('button', { name: 'Change the price' }).click()
  await expect(page.getByText('₹8,999')).toBeVisible()

  await itsPage.click()
  await expect(page).toHaveTitle(new RegExp(`^Acme .* Pocket 5 \\| ${SHOP_NAME}$`))
  await expect(page.getByRole('main')).toContainText('₹8,999')
  await expect(page.getByRole('definition').filter({ hasText: '2 pieces' })).toBeVisible()

  await page.goto(`/admin/products?text=p5-${own}-blue`)
  await expect(page.getByRole('link', { name: 'Pocket 5' })).toBeVisible()
  await expect(page.getByText('2 versions from ₹8,999')).toBeVisible()
  await look()
})
