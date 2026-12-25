import type { Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const PAY_PAGE = new RegExp(`/orders/${NUMBER.source}/pay$`)
const PLACED = new RegExp(`/orders/${NUMBER.source}/confirmation$`)

// B2 asks for the refusal of a cancel that another tab made first, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 and B2 of docs/design/test/issue-153-admin-cancels-with-refund.md. */
test('an admin cancels a paid order, the money goes back once, and a cancel from another tab is told apart', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // The admin has the page that look() looks at. The shopper's pages are looked at by #137.
  const shopper = await browser.newPage()
  await becomeAdmin(page)
  try {
    const sku = await onSale(page)
    await cancelPaidOrder(shopper, page, sku, look)
    await cancelledInAnotherTab(shopper, page, sku, look)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await shopper.close()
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
    modelNumber: `AC-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const read = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await read.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
  return sku!.id
}

/** A new shopper orders the charger, online and paid at the stand-in for Razorpay, or in cash. */
async function ordered(shopper: Page, sku: string, cash: boolean) {
  await shopper.context().clearCookies()
  const email = await becomeShopper(shopper)
  await post(shopper, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(shopper, '/api/v1/cart/items', { sku, quantity: 1 })
  await shopper.goto('/checkout')
  const main = shopper.getByRole('main')
  if (cash) await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
  await main
    .getByRole('region', { name: 'What it costs' })
    .getByRole('button', { name: 'Place order' })
    .click()
  await expect(shopper).toHaveURL(cash ? PLACED : PAY_PAGE)
  const number = NUMBER.exec(shopper.url())![0]
  if (!cash) {
    const paying = shopper.frameLocator('iframe[title="Razorpay"]')
    await paying.getByLabel('Card').check()
    await paying.getByRole('button', { name: 'Pay', exact: true }).click()
    await expect(shopper).toHaveURL(PLACED)
  }
  return { email, number }
}

// B1: the dialog names the order and the money; after the cancel, one refund, and the shopper is told why.
async function cancelPaidOrder(shopper: Page, admin: Page, sku: string, look: () => Promise<void>) {
  const { email, number } = await ordered(shopper, sku, false)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await expect(admin.getByRole('heading', { level: 1 })).toHaveText(`Order ${number}`)
  await expect(main).toContainText('PaymentPaid online')
  const cancel = main.getByRole('button', { name: 'Cancel this order' })
  await expect(cancel).toBeVisible()
  await look()

  await cancel.click()
  const dialog = admin.getByRole('alertdialog', { name: `Cancel order ${number}?` })
  await expect(dialog).toContainText(
    '₹9,999 goes back to the shopper, to the account or card that paid it.',
  )
  // Nothing goes without a reason and a note.
  await dialog.getByRole('button', { name: 'Cancel the order' }).click()
  await expect(dialog).toContainText('Please choose why.')
  await expect(dialog).toContainText('Please write a note for the shop.')
  await dialog.getByLabel('Why').selectOption({ label: 'Out of stock, or damaged' })
  await dialog.getByLabel('Note for the shop').fill('The last one fell off the shelf.')
  await look()
  await dialog.getByRole('button', { name: 'Cancel the order' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'cancelled' })).toHaveText(
    'The order is cancelled.',
  )
  await expect(dialog).toBeHidden()
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Cancelled')
  await expect(cancel).toHaveCount(0)
  const happened = main.getByRole('region', { name: 'What happened' })
  await expect(happened).toContainText('Why: Out of stock, or damaged')
  await expect(happened).toContainText('The last one fell off the shelf.')

  // The stand-in sends the refund back at once, and the shop hears of it by itself: look again until then.
  await expect(async () => {
    await admin.goto(`/admin/orders/${number}`)
    await expect(main).toContainText('PaymentPaid online, and refunded', { timeout: 1_000 })
  }).toPass({ timeout: 30_000 })
  const refunds = main.getByRole('region', { name: 'Refunds' }).getByRole('listitem')
  await expect(refunds).toHaveCount(1)
  await expect(refunds).toContainText(
    'Sent back to the shopper ₹9,999 of payment 1, because the order was cancelled',
  )
  await look()

  // The account's, the payment's, the cancel's and the refund's.
  const emails = await emailsTo(email, 4)
  const [cancelled] = emails.filter(
    ({ Subject }) => Subject === `Your order ${number} is cancelled`,
  )
  expect(cancelled!.Text).toContain(
    `We are sorry: we have cancelled order ${number}, because we cannot send it.`,
  )
  expect(cancelled!.Text).toContain('We have started the refund of ₹9,999')
  expect(cancelled!.Text).not.toContain('fell off the shelf')
}

// B2: another tab cancelled the order while this page still showed it confirmed.
async function cancelledInAnotherTab(
  shopper: Page,
  admin: Page,
  sku: string,
  look: () => Promise<void>,
) {
  const { number } = await ordered(shopper, sku, true)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const cancel = main.getByRole('button', { name: 'Cancel this order' })
  await expect(cancel).toBeVisible()
  await postOnce(admin, `/api/v1/admin/orders/${number}/cancellation`, {
    from: 'CONFIRMED',
    reason: 'SHOPPER_ASKED',
    note: 'The shopper phoned.',
  })

  await cancel.click()
  const dialog = admin.getByRole('alertdialog', { name: `Cancel order ${number}?` })
  await expect(dialog).toContainText('It was to be paid in cash on delivery, so nothing goes back.')
  await dialog.getByLabel('Why').selectOption({ label: 'Another reason' })
  await dialog.getByLabel('Note for the shop').fill('Asked twice.')
  await dialog.getByRole('button', { name: 'Cancel the order' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody changed this order since you looked.',
  )
  await expect(dialog).toBeHidden()
  // The page loaded the order again: cancelled, by the other tab, and nothing more to press.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Cancelled')
  await expect(main.getByRole('button', { name: 'Cancel this order' })).toHaveCount(0)
  const happened = main.getByRole('region', { name: 'What happened' })
  await expect(happened).toContainText('Why: The shopper asked for it')
  await expect(happened).not.toContainText('Asked twice.')
  await look()
}
