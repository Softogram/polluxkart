import type { Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo, pageIn } from './inbox'
import { goByKeyboard } from './keyboard'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const PAY_PAGE = new RegExp(`/orders/${NUMBER.source}/pay$`)
const PLACED = new RegExp(`/orders/${NUMBER.source}/confirmation$`)

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 and B2 of docs/design/test/issue-137-shopper-cancels-before-packing.md. */
test('a shopper cancels an order before it is packed, in cash with the keyboard and paid online, and gets the money back', async ({
  page,
  look,
  browser,
  browserName,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    const sku = await onSale(admin)
    await cancelInCash(page, sku, look, browserName)
    await cancelPaidOnline(page, sku, look)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})

/** A charger of ₹9,999 with five in stock, delivered everywhere in 2 to 4 days, also in cash. */
async function onSale(admin: Page): Promise<string> {
  const own = ownLetters()
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `CN-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const read = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await read.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
  return sku!.id
}

/** A new shopper with an address and the charger in the cart, on the checkout. */
async function readyToOrder(page: Page, sku: string): Promise<string> {
  const shopper = await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(page, '/api/v1/cart/items', { sku, quantity: 1 })
  await page.goto('/checkout')
  return shopper
}

/** Places the order on the checkout, and returns its number from the page that it leads to. */
async function place(page: Page, leadsTo: RegExp): Promise<string> {
  await page
    .getByRole('main')
    .getByRole('region', { name: 'What it costs' })
    .getByRole('button', { name: 'Place order' })
    .click()
  await expect(page).toHaveURL(leadsTo)
  return NUMBER.exec(page.url())![0]
}

// B1: only with the keyboard. The question names the order, and nothing is to be paid.
async function cancelInCash(
  page: Page,
  sku: string,
  look: () => Promise<void>,
  browserName: string,
) {
  const shopper = await readyToOrder(page, sku)
  await page
    .getByRole('main')
    .getByRole('radio', { name: /Cash on Delivery/ })
    .check()
  const number = await place(page, PLACED)
  await page.goto(`/account/orders/${number}`)
  const main = page.getByRole('main')
  const standing = main.getByRole('region', { name: `Order ${number}` })
  await expect(standing).toContainText('Confirmed')
  const cancel = main.getByRole('button', { name: 'Cancel order' })
  await expect(cancel).toBeVisible()
  await look()

  await goByKeyboard(cancel, browserName)
  await page.keyboard.press('Enter')
  const question = page.getByRole('alertdialog', { name: `Cancel order ${number}?` })
  await expect(question).toBeVisible()
  await expect(question).toContainText('so you pay nothing')
  // The browser puts the focus on the first button of the question, the one that changes nothing.
  await expect(question.getByRole('button', { name: 'Go back' })).toBeFocused()
  await look()
  const yes = question.getByRole('button', { name: 'Cancel the order' })
  await goByKeyboard(yes, browserName)
  await expect(yes).toBeFocused()
  await page.keyboard.press('Enter')

  await expect(main.getByRole('status').filter({ hasText: 'cancelled' })).toHaveText(
    'Your order is cancelled.',
  )
  await expect(question).toBeHidden()
  await expect(standing).toContainText('Cancelled')
  await expect(standing).toContainText('This order is cancelled.')
  await expect(cancel).toHaveCount(0)
  await look()

  // The email of the account, the order's, and the cancel's, the newest first.
  const [cancelled] = await emailsTo(shopper, 3)
  expect(cancelled!.Subject).toBe(`Your order ${number} is cancelled`)
  expect(cancelled!.Text).toContain('you pay nothing for it')
  expect(pageIn(cancelled!)).toBe(`/account/orders/${number}`)

  // A page loaded anew offers no cancel either.
  await page.reload()
  await expect(standing).toContainText('Cancelled')
  await expect(main.getByRole('button', { name: 'Cancel order' })).toHaveCount(0)
}

// B2: paid at the stand-in for Razorpay, the question names what goes back, and the refund comes by itself.
async function cancelPaidOnline(page: Page, sku: string, look: () => Promise<void>) {
  await page.context().clearCookies()
  const shopper = await readyToOrder(page, sku)
  const main = page.getByRole('main')
  await expect(main.getByRole('radio', { name: /Pay online/ })).toBeChecked()
  const number = await place(page, PAY_PAGE)
  const paying = page.frameLocator('iframe[title="Razorpay"]')
  await paying.getByLabel('Card').check()
  await paying.getByRole('button', { name: 'Pay', exact: true }).click()
  await expect(page).toHaveURL(PLACED)
  await page.goto(`/account/orders/${number}`)
  const standing = main.getByRole('region', { name: `Order ${number}` })
  await expect(standing).toContainText('Paid online.')

  await main.getByRole('button', { name: 'Cancel order' }).click()
  const question = page.getByRole('alertdialog', { name: `Cancel order ${number}?` })
  await expect(question).toContainText(
    'We give back all ₹9,999 to the account or card that you paid with.',
  )
  await look()
  await question.getByRole('button', { name: 'Cancel the order' }).click()
  await expect(main.getByRole('status').filter({ hasText: 'cancelled' })).toHaveText(
    'Your order is cancelled.',
  )
  await expect(standing).toContainText('Cancelled')

  // The stand-in sends a refund back at once, and the shop hears of it by itself: look again until then.
  await expect(async () => {
    await page.goto(`/account/orders/${number}`)
    await expect(standing).toContainText('Paid online, and refunded.', { timeout: 1_000 })
  }).toPass({ timeout: 30_000 })
  await look()

  // The account's, the payment's, the cancel's and the refund's.
  const emails = await emailsTo(shopper, 4)
  const titled = (subject: string) => emails.filter(({ Subject }) => Subject === subject)
  const [cancelled] = titled(`Your order ${number} is cancelled`)
  expect(cancelled!.Text).toContain('We have started the refund of ₹9,999')
  const [refunded] = titled(`Your refund for order ${number} is on its way`)
  expect(refunded!.Text).toContain('We have sent ₹9,999 of order')
}
