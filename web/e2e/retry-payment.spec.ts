import type { Page } from '@playwright/test'
import { SHOP_NAME } from '../src/lib/shop'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

// The golden path "retry after a dismissed payment" (#141, E1 to E3 and E5 of
// docs/design/test/issue-141-retry-payment.md), in the window of the stand-in for Razorpay.
const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const PAY_PAGE = new RegExp(`/orders/${NUMBER.source}/pay$`)
const CONFIRMATION = new RegExp(`/orders/${NUMBER.source}/confirmation$`)

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('a shopper who closed the payment window pays from the order page, with a new attempt', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    await closeThenPayAgain(page, admin, look)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})

/** The Razorpay order that the window on the page was opened for. */
async function windowFor(page: Page) {
  const shown = page.locator('iframe[title="Razorpay"]')
  await expect(shown).toHaveCount(1)
  return new URL((await shown.getAttribute('src'))!).searchParams.get('order_id')
}

async function closeThenPayAgain(page: Page, admin: Page, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 })
  const cable = await sell(admin, {
    name: `Cable ${own}`,
    modelNumber: `RT-${own}`,
    category: `Cables ${own}`,
    brand: `Quorra ${own}`,
    pricePaise: 49_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${cable.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

  await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
  const main = page.getByRole('main')
  const asked: string[] = []
  page.on('request', (request) => asked.push(request.url()))
  const startings = () =>
    asked.filter((address) => /\/api\/v1\/orders\/[^/]+\/payments$/.test(address))

  // The order is placed, and its window opens for attempt 1.
  await page.goto('/checkout')
  const costs = main.getByRole('region', { name: 'What it costs' })
  await expect(costs).toContainText('Total₹499')
  await costs.getByRole('button', { name: 'Place order' }).click()
  await expect(page).toHaveURL(PAY_PAGE)
  const number = NUMBER.exec(page.url())![0]
  const paying = page.frameLocator('iframe[title="Razorpay"]')
  await expect(paying.getByText(`${SHOP_NAME} asks for ₹499.00.`)).toBeVisible()
  const first = await windowFor(page)
  expect(startings()).toHaveLength(1)

  // E1: the shopper closes it, and goes to the order, which waits and offers "Pay now".
  await paying.getByRole('button', { name: 'Close' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('You closed the payment window')
  await main.getByRole('link', { name: 'See your order' }).click()
  await expect(page).toHaveURL(new RegExp(`/account/orders/${number}$`))
  const standing = main.getByRole('region', { name: `Order ${number}` })
  await expect(standing).toContainText('Waiting for payment')
  await expect(standing).toContainText('Online, not paid yet.')
  await expect(standing).toContainText(
    /Your order waits for its payment until \d{1,2}:\d{2}\s[ap]m\./,
  )
  const payNow = standing.getByRole('link', { name: 'Pay now' })
  await expect(payNow).toBeVisible()
  await look()

  // E2: "Pay now" loads the pay page from the beginning, which starts attempt 2 with its own Razorpay order.
  await payNow.click()
  await expect(page).toHaveURL(PAY_PAGE)
  await expect(paying.getByText(`${SHOP_NAME} asks for ₹499.00.`)).toBeVisible()
  const second = await windowFor(page)
  expect(second).toMatch(/^order_[0-9A-Za-z]{14}$/)
  expect(second).not.toBe(first)
  expect(startings()).toHaveLength(2)

  // E3: paid, the order is confirmed, and nothing offers to pay it any more.
  await paying.getByLabel('Card').check()
  await paying.getByRole('button', { name: 'Pay', exact: true }).click()
  await expect(page).toHaveURL(CONFIRMATION)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Thank you, your order is placed',
  )
  await expect(main.getByRole('link', { name: 'Pay now' })).toHaveCount(0)
  await page.goto(`/account/orders/${number}`)
  await expect(standing).toContainText('Confirmed')
  await expect(standing).toContainText('Paid online.')
  await expect(main.getByRole('link', { name: 'Pay now' })).toHaveCount(0)
  await look()
  await page.goto(`/orders/${number}/pay`)
  await expect(page).toHaveURL(CONFIRMATION)
  expect(startings()).toHaveLength(2)
}
