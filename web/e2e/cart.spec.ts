import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { postOnce } from './shopper'

const STOCK = '/api/v1/admin/inventory/stock'

/** The id of the version of a product that has this choice. */
async function versionWith(admin: Page, product: string, choice: string): Promise<string> {
  const answer = await admin.request.get(`/api/v1/admin/catalog/products/${product}`)
  const { skus } = (await answer.json()) as { skus: { id: string; options: object }[] }
  return skus.find(({ options }) => Object.values(options).includes(choice))!.id
}

test('a guest fills a cart from a list and from a page, and changes it', async ({
  page,
  look,
  browser,
  browserName,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = await add(admin, 'categories', { name: `Phones ${own}` })
  const colour = await add(admin, `categories/${category}/fields`, {
    ...{ kind: 'CHOICE', label: 'Colour', group: 'Body', unit: null, choices: ['Black', 'Green'] },
    ...{ filterable: true, comparable: true, variant: true },
  })
  const brand = await add(admin, 'brands', { name: `Zorvex ${own}` })
  const pocket = await sell(admin, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category: { id: category },
    brand: { id: brand },
    pricePaise: 999_900,
    versions: [
      { options: { [colour]: 'Black' }, pricePaise: 999_900 },
      { options: { [colour]: 'Green' }, pricePaise: 1_049_900 },
    ],
  })
  const sleeve = await sell(admin, {
    name: `Sleeve ${own}`,
    modelNumber: `SL-${own}`,
    category: { id: category },
    brand: { id: brand },
    pricePaise: 99_900,
    versions: [{ options: { [colour]: 'Black' } }],
  })
  for (const sku of [
    await versionWith(admin, pocket.id, 'Black'),
    await versionWith(admin, sleeve.id, 'Black'),
  ]) {
    await postOnce(admin, `${STOCK}/${sku}/receipts`, { quantity: 5 })
  }
  await admin.close()
  const address = `/p/zorvex-${own}-pocket-${own}`
  const main = page.getByRole('main')
  const lines = main.getByRole('listitem')
  const summary = main.getByRole('region', { name: 'Summary' })

  // Before anything goes in.
  await page.goto('/cart')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your cart is empty')
  await expect(main.getByRole('link', { name: 'Go shopping' })).toHaveAttribute('href', '/')
  await look()

  // A card adds a product that has one version, and leads to the page of one that has two.
  await page.goto(`/c/phones-${own}`)
  const sleeveCard = main.getByRole('article').filter({ hasText: `Sleeve ${own}` })
  const pocketCard = main.getByRole('article').filter({ hasText: `Pocket ${own}` })
  await expect(
    pocketCard.getByRole('link', { name: `Choose a version of Pocket ${own}` }),
  ).toBeVisible()
  await sleeveCard.getByRole('button', { name: `Add to cart Sleeve ${own}` }).click()
  // The card's region of "Add to cart", and not the one of its heart, which stays empty.
  await expect(sleeveCard.getByRole('status').filter({ hasText: 'Added' })).toHaveText(
    'Added to your cart. Go to your cart',
  )
  await expect(sleeveCard.getByRole('status').filter({ hasNotText: 'Added' })).toHaveText('')
  await look()

  // The page of a version adds that version.
  await page.goto(`${address}?spec=colour%3ABlack`)
  await main.getByRole('button', { name: 'Add to cart' }).click()
  await expect(main.getByText('Added to your cart.')).toBeVisible()
  await look()

  // The newest first, and every amount from the server.
  await page.getByRole('banner').getByRole('button', { name: 'Cart, 2 items' }).click()
  await page
    .getByRole('dialog', { name: 'Your cart' })
    .getByRole('link', { name: 'View cart' })
    .click()
  await expect(page).toHaveURL(/\/cart$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your cart')
  await expect(lines).toHaveCount(2)
  await expect(lines.nth(0)).toContainText(`Pocket ${own}, Black`)
  await expect(lines.nth(0)).toContainText('₹9,999 each')
  await expect(lines.nth(1)).toContainText(`Sleeve ${own}, Black`)
  await expect(summary).toContainText('Subtotal (2 items)')
  await expect(summary).toContainText('₹10,998')
  await look()

  const pocketLine = lines.filter({ hasText: `Pocket ${own}` })
  await pocketLine.getByRole('button', { name: `One more Pocket ${own}` }).click()
  await expect(pocketLine.getByRole('group')).toContainText('2')
  await expect(pocketLine).toContainText('₹19,998')
  await expect(summary).toContainText('Subtotal (3 items)')
  await expect(summary).toContainText('₹20,997')

  await pocketLine.getByRole('button', { name: `One fewer Pocket ${own}` }).click()
  await expect(summary).toContainText('Subtotal (2 items)')
  await expect(summary).toContainText('₹10,998')

  await lines
    .filter({ hasText: `Sleeve ${own}` })
    .getByRole('button', { name: /^Remove/ })
    .click()
  await expect(lines).toHaveCount(1)
  await expect(summary).toContainText('Subtotal (1 item)')
  await expect(summary).toContainText('₹9,999')
  await look()

  // It is kept by the browser, for the next visit.
  await page.reload()
  await expect(lines).toHaveCount(1)
  await expect(summary).toContainText('₹9,999')

  // Only with the keyboard: the focus stays on the button that was pressed.
  const more = pocketLine.getByRole('button', { name: `One more Pocket ${own}` })
  await goByKeyboard(more, browserName)
  await page.keyboard.press('Enter')
  await expect(summary).toContainText('Subtotal (2 items)')
  await expect(more).toBeFocused()
  await look()

  // A version that is out of stock cannot go in, and the page says why.
  await page.goto(`${address}?spec=colour%3AGreen`)
  await expect(main.getByRole('button', { name: 'Add to cart' })).toHaveCount(0)
  await expect(
    main.getByText('This version cannot go into your cart while it is out of stock.'),
  ).toBeVisible()
  await look()
})
