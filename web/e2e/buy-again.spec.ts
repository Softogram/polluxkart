import type { Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 to B4 of docs/design/test/issue-356-buy-again.md. */
test('a shopper buys a past order again, and every product that cannot go into the cart is named', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    await buyAgainAndLook(page, admin, look)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})

async function buyAgainAndLook(page: Page, admin: Page, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const onSale = async (name: string, pricePaise: number) => {
    const product = await sell(admin, {
      name: `${name} ${own}`,
      modelNumber: `BA-${name}-${own}`,
      category: `Chargers ${name} ${own}`,
      brand: `Zorvex ${name} ${own}`,
      pricePaise,
    })
    const read = await admin.request.get(`/api/v1/admin/catalog/products/${product.id}`)
    const [sku] = ((await read.json()) as { skus: { id: string }[] }).skus
    await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
    return { ...product, sku: sku!.id }
  }
  const charger = await onSale('Charger', 999_900)
  const cable = await onSale('Cable', 49_900)

  // B1: an order in cash of two chargers and a cable. Then the shop stops selling the cable.
  await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  // The cart is the newest first, and so is the order: the chargers are its first line.
  await post(page, '/api/v1/cart/items', { sku: cable.sku, quantity: 1 })
  await post(page, '/api/v1/cart/items', { sku: charger.sku, quantity: 2 })
  const main = page.getByRole('main')
  await page.goto('/checkout')
  await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
  await main
    .getByRole('region', { name: 'What it costs' })
    .getByRole('button', { name: 'Place order' })
    .click()
  await expect(page).toHaveURL(/\/orders\/[A-Z]{2}\d{4}-\d{5,}\/confirmation$/)
  const number = NUMBER.exec(page.url())![0]
  await cable.stopSelling()
  const cart = page.getByRole('banner').getByRole('button', { name: /^Cart/ })
  await page.goto(`/account/orders/${number}`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Order ${number}`)
  await expect(cart).toHaveAccessibleName('Cart')
  const buyAgain = main.getByRole('button', { name: 'Buy again' })
  // The status of "Buy again" stands beside it; "Cancel order" has its own (#137).
  const said = buyAgain.locator('..').getByRole('status')
  await expect(buyAgain).toBeVisible()
  await expect(said).toHaveText('')
  await look()

  // B2: the charger goes in at its quantity, and the cable is named.
  await buyAgain.click()
  await expect(said).toContainText(
    "1 of 2 products from this order is in your cart, at today's prices.",
  )
  await expect(said.getByRole('listitem')).toHaveText([
    `Zorvex Cable ${own} Cable ${own}: no longer on sale.`,
  ])
  await expect(cart).toHaveAccessibleName('Cart, 2 items')
  await expect(page).toHaveURL(new RegExp(`/account/orders/${number}$`))
  await look()

  // B3: the cart holds the charger, twice, at today's price.
  await said.getByRole('link', { name: 'Go to your cart' }).click()
  await expect(page).toHaveURL(/\/cart$/)
  const line = main.getByRole('listitem').filter({ hasText: `Charger ${own}` })
  await expect(line.getByRole('group', { name: `Quantity of Charger ${own}` })).toHaveText('2')
  await expect(line).toContainText('₹9,999 each')
  await expect(main).not.toContainText(`Cable ${own}`)
  await look()

  // B4: a second press puts nothing in twice.
  await page.goto(`/account/orders/${number}`)
  await buyAgain.click()
  await expect(said).toContainText(
    "1 of 2 products from this order is in your cart, at today's prices.",
  )
  await expect(said.getByRole('listitem')).toHaveText([
    `Zorvex Charger ${own} Charger ${own}: it was in your cart already.`,
    `Zorvex Cable ${own} Cable ${own}: no longer on sale.`,
  ])
  await expect(cart).toHaveAccessibleName('Cart, 2 items')
}
