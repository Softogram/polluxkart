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

  const title = page.getByRole('heading', { level: 1 })
  const step = (name: string) =>
    expect(
      page.getByRole('navigation', { name: 'Steps' }).locator('[aria-current="step"]'),
    ).toContainText(name)

  // Step 1: about it. The description shows as shoppers will read it, and HTML in it stays text.
  await page.goto('/admin/products/new')
  await step('About it')
  await page.getByLabel('Name').fill('Pocket 5')
  await page.getByLabel('Category').selectOption(`Phones ${own}`)
  await page.getByLabel('Brand').selectOption(`Acme ${own}`)
  await page
    .getByLabel('Description (optional)')
    .fill('A small phone.\n\n- Two cameras\n- <b>5G</b>')
  const preview = page.getByRole('region', { name: 'What shoppers will see' })
  await expect(preview.getByRole('listitem').filter({ hasText: '<b>5G</b>' })).toBeVisible()
  await page.getByLabel('HSN code').fill('8517')
  await page.getByLabel('GST rate in percent').fill('18')
  await page.getByLabel('Country where it was made').selectOption('India')
  await page.getByLabel('Manufacturer or importer').fill('Acme, 1 Example Road, Pune 411001')
  await page.getByLabel('Pieces in the box').fill('2')
  await look()
  await page.getByRole('button', { name: 'Save, and go on to the versions' }).click()

  // Step 2: versions and prices, each saved when it is added, and the form stays for the next one.
  await expect(title).toHaveText('Pocket 5')
  await step('Versions and prices')
  await expect(page.getByText('Draft', { exact: true })).toBeVisible()
  for (const [colour, price] of [
    ['Black', '9999'],
    ['Blue', '10,499'],
  ] as const) {
    await page.getByLabel('Colour').selectOption(colour)
    await page.getByLabel('Code').fill(`P5-${own}-${colour}`)
    await page.getByLabel('MRP in rupees').fill('12999')
    await page.getByLabel('Price in rupees').fill(price)
    if (colour === 'Black') await look()
    await page.getByRole('button', { name: 'Add this version' }).click()
    await expect(
      page.getByRole('status').filter({ hasText: `P5-${own}-${colour} is added.` }),
    ).toBeVisible()
    await expect(page.getByRole('link', { name: `Change ${colour}` })).toBeVisible()
  }
  await look()
  await page.getByRole('link', { name: 'Go on to the pictures' }).click()

  // Step 3: pictures.
  await step('Pictures')
  const photo = await painted(page, 'image/jpeg', 800, 800)
  await page
    .getByLabel('Add pictures')
    .setInputFiles({ name: 'front.jpg', mimeType: 'image/jpeg', buffer: photo })
  await page.getByLabel('What is to be seen on it').fill('Pocket 5 from the front, in blue')
  await page.getByLabel('Versions on it').selectOption('Colour: Blue')
  await expect(page.getByText('Main picture')).toBeVisible()
  await look()
  await page.getByRole('button', { name: 'Save, and go on to the specifications' }).click()

  // Step 4: specifications.
  await step('Specifications')
  await page.getByLabel('5G').selectOption('Yes')
  await look()
  await page.getByRole('button', { name: 'Save, and go on to the last step' }).click()

  // Step 5: check and sell. Every part is there, so the way onto the shelf is open.
  await step('Check and sell')
  const parts = page.getByRole('region', { name: 'Is everything there?' })
  await expect(parts.getByText('2 versions from ₹9,999')).toBeVisible()
  await expect(parts.getByText('1 picture')).toBeVisible()
  await expect(parts.getByText('1 of 1 known. Shoppers see only those.')).toBeVisible()
  // Nobody can open it before it is on sale.
  const itsPage = page.getByRole('link', { name: `/p/acme-${own.toLowerCase()}-pocket-5` })
  await expect(itsPage).toHaveCount(0)
  await look()
  await page.getByRole('button', { name: 'Put it on sale' }).click()

  // On sale now: its own page, versions first.
  await expect(page.getByText('On sale', { exact: true })).toBeVisible()
  await expect(page.getByRole('navigation', { name: 'Steps' })).toHaveCount(0)
  await expect(page.getByRole('definition').filter({ hasText: '2 pieces' })).toBeVisible()
  await expect(page.getByRole('definition').filter({ hasText: 'Yes' })).toBeVisible()
  await expect(page.getByRole('img', { name: 'Pocket 5 from the front, in blue' })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Take it off sale' })).toBeVisible()
  await look()

  await page.getByRole('link', { name: 'Change Black' }).click()
  await page.getByLabel('Price in rupees').fill('8999')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByText('From ₹9,999 to ₹8,999.')).toBeVisible()
  await look()
  await page.getByRole('button', { name: 'Change the price' }).click()
  await expect(title).toHaveText('Pocket 5')
  // The table on a laptop, the cards on a phone: only one of them shows.
  await expect(
    page.getByText('₹8,999', { exact: true }).filter({ visible: true }).first(),
  ).toBeVisible()

  await itsPage.click()
  await expect(page).toHaveTitle(new RegExp(`^Acme .* Pocket 5 \\| ${SHOP_NAME}$`))
  await expect(page.getByRole('main')).toContainText('₹8,999')
  await expect(page.getByRole('definition').filter({ hasText: '2 pieces' })).toBeVisible()

  await page.goto(`/admin/products?text=p5-${own}-blue`)
  await expect(page.getByRole('link', { name: 'Pocket 5' })).toBeVisible()
  await expect(
    page.getByText(/^(2 versions )?from ₹8,999$/).filter({ visible: true }),
  ).toBeVisible()
  await look()
})

test('an admin stops after a step, and finds the draft among the drafts', async ({
  page,
  look,
}) => {
  test.slow()
  const own = randomUUID().slice(0, 8).toUpperCase()
  await becomeAdmin(page)
  const add = async (what: string, data: object) => {
    const answer = await post(page, `/api/v1/admin/catalog/${what}`, data)
    return ((await answer.json()) as { id: string }).id
  }
  await add('categories', { name: `Cables ${own}` })
  await add('brands', { name: `Wired ${own}` })

  await page.goto('/admin/products/new')
  await page.getByLabel('Name').fill(`Cable ${own}`)
  await page.getByLabel('Category').selectOption(`Cables ${own}`)
  await page.getByLabel('Brand').selectOption(`Wired ${own}`)
  await page.getByRole('button', { name: 'Save and stop here' }).click()

  await expect(page).toHaveURL(/\/admin\/products\?status=DRAFT$/)
  const drafts = page.getByRole('navigation', { name: 'Products by state' })
  await expect(drafts.getByRole('link', { name: 'Drafts' })).toHaveAttribute('aria-current', 'page')
  await look()
  await page.getByRole('link', { name: `Cable ${own}` }).click()

  // A draft opens at its last step, which says what it still needs and where to go for it.
  const next = page.getByRole('region', { name: 'Next step' })
  await expect(next.getByRole('heading', { name: 'Before it can go on sale' })).toBeVisible()
  await expect(next).toContainText('a version with a price')
  await expect(page.getByRole('button', { name: 'Put it on sale' })).toHaveCount(0)
  await look()
  await next.getByRole('link', { name: /^Go to / }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Cable ${own}`)
})
