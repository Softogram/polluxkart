import type { Browser, Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD, post, postOnce } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('a shopper finds their orders in their account, the newest first, and nobody else does', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    await orderTwiceAndLook(page, admin, look, browser)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})

async function orderTwiceAndLook(
  page: Page,
  admin: Page,
  look: () => Promise<void>,
  browser: Browser,
) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `OH-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

  const email = await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  const main = page.getByRole('main')
  const place = async (cash: boolean) => {
    await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
    await page.goto('/checkout')
    if (cash) await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
    await main
      .getByRole('region', { name: 'What it costs' })
      .getByRole('button', { name: 'Place order' })
      .click()
    // An order paid online goes on to the page that pays it (#138), a cash order to its confirmation.
    await expect(page).toHaveURL(
      cash
        ? /\/orders\/[A-Z]{2}\d{4}-\d{5,}\/confirmation$/
        : /\/orders\/[A-Z]{2}\d{4}-\d{5,}\/pay$/,
    )
    return NUMBER.exec(page.url())![0]
  }

  // B1: one order online, which waits for its payment, then one in cash. The account leads to both.
  const online = await place(false)
  const cash = await place(true)
  await expect(main.getByRole('link', { name: 'All your orders' })).toBeVisible()
  await page.goto('/account')
  await main.getByRole('link', { name: 'Your orders' }).click()
  await expect(page).toHaveURL(/\/account\/orders$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your orders')
  const orders = main.getByRole('listitem')
  await expect(orders).toHaveCount(2)
  await expect(main).toContainText('2 orders, the newest first')
  await expect(orders.nth(0)).toContainText(`Order ${cash}Confirmed`)
  await expect(orders.nth(0)).toContainText(`Zorvex ${own} Charger ${own}`)
  await expect(orders.nth(0)).toContainText('1 item, ₹9,999')
  await expect(orders.nth(1)).toContainText(`Order ${online}Waiting for payment`)
  await look()

  // B2: the order in cash, on its own page.
  await orders
    .nth(0)
    .getByRole('link', { name: `Order ${cash}` })
    .click()
  await expect(page).toHaveURL(new RegExp(`/account/orders/${cash}$`))
  const standing = main.getByRole('region', { name: `Order ${cash}` })
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Order ${cash}`)
  await expect(standing).toContainText('Confirmed')
  await expect(standing).toContainText(
    'We are getting it ready. It comes in 2 to 4 days from the day of the order.',
  )
  await expect(standing).toContainText('Placed on ')
  await expect(standing).toContainText('Cash on Delivery: you pay ₹9,999 when the parcel comes.')
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText('Placed on ')
  await expect(
    main
      .getByRole('region', { name: 'What you ordered' })
      .getByRole('listitem')
      .filter({ hasText: `Charger ${own}` }),
  ).toContainText('Quantity 1 at ₹9,999 each₹9,999')
  await expect(main.getByRole('region', { name: 'What it costs' })).toContainText('Total₹9,999')
  await look()

  // B3: back to the list.
  await main.getByRole('link', { name: 'All your orders' }).click()
  await expect(page).toHaveURL(/\/account\/orders$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your orders')

  // B4: another shopper gets the page "not found" for the order, and a list of their own, which is empty.
  const other = await browser.newContext()
  try {
    const stranger = await other.newPage()
    await becomeShopper(stranger)
    const answer = await stranger.goto(`/account/orders/${cash}`)
    expect(answer!.status()).toBe(404)
    await expect(stranger.getByRole('main')).toContainText('We could not find this page')
    await expect(stranger.locator('body')).not.toContainText(cash)
    await expect(stranger.locator('body')).not.toContainText('Priya')
    await stranger.goto('/account/orders')
    await expect(stranger.getByRole('main')).toContainText('You have no orders yet')
    await expect(stranger.locator('body')).not.toContainText(cash)
    await expect(stranger.locator('body')).not.toContainText(online)
  } finally {
    await other.close()
  }

  // B5: signed out, the list asks to sign in, and then shows the orders.
  const away = await browser.newContext()
  try {
    const visitor = await away.newPage()
    await visitor.goto('/account/orders')
    await expect(visitor).toHaveURL(/\/login\?next=/)
    await visitor.getByLabel('Email address').fill(email)
    await visitor.getByLabel('Password', { exact: true }).fill(PASSWORD)
    await visitor.keyboard.press('Enter')
    await expect(visitor).toHaveURL(/\/account\/orders$/)
    await expect(visitor.getByRole('main').getByRole('listitem')).toHaveCount(2)
  } finally {
    await away.close()
  }
}
