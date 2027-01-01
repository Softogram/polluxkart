import type { Page } from '@playwright/test'
import { listed, openArea } from './admin-frame'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { isBesideThePage } from './filters'
import { ownLetters, sell } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('an admin adds a coupon, a shopper applies it and places the order, and its limit then holds', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // A context of its own, because axe looks only at pages of one.
  const context = await browser.newContext()
  const admin = await context.newPage()
  const errors = errorsOf(admin)
  await becomeAdmin(admin)
  try {
    // The shop keeps its coupons between two runs, and never deletes one.
    const code = `E2E${ownLetters()}`
    await addCoupon(admin, code)
    expect(errors).toEqual([])
    await useIt(page, admin, code, look)
    await seeItUsedAndPause(admin, code)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await context.close()
  }
})

/** ₹500 off goods of ₹1,000 or more, for one order of all shoppers together. */
async function addCoupon(admin: Page, code: string) {
  const title = admin.getByRole('heading', { level: 1 })
  await admin.goto('/admin')
  await openArea(admin, 'Coupons')
  await expect(title).toHaveText('Coupons')
  await admin.getByRole('main').getByRole('link', { name: 'Add a coupon' }).click()
  await expect(title).toHaveText('Add a coupon')
  expect(await problemsOf(admin)).toEqual([])

  // In small letters, as somebody types it: the shop keeps it in capitals.
  await admin.getByLabel('Code', { exact: true }).fill(code.toLowerCase())
  await admin.getByRole('radio', { name: /An amount off the goods/ }).check()
  await admin.getByLabel('Amount off in rupees', { exact: true }).fill('500')
  await admin.getByLabel('Smallest order, in rupees (optional)', { exact: true }).fill('1,000')
  await admin.getByLabel('All shoppers together (optional)', { exact: true }).fill('1')
  await admin.getByRole('button', { name: 'Add the coupon' }).click()

  await expect(title).toHaveText(code.toUpperCase())
  await expect(admin.getByRole('main')).toContainText(
    '₹500 off the goods, for goods of ₹1,000 or more.',
  )
  // Look B of #428: the use in its own box, the number large above what it is of.
  await expect(admin.getByRole('region', { name: 'Used so far' })).toHaveText(
    'Used so far0of 1 orders',
  )
  await expect(admin.getByRole('main')).toContainText('Running')
  expect(await problemsOf(admin)).toEqual([])
}

/** One charger of ₹2,999: the coupon takes ₹500 off. Then the coupon is used up for the next order. */
async function useIt(page: Page, admin: Page, code: string, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `CPN-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 299_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

  await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
  const main = page.getByRole('main')
  const costs = main.getByRole('region', { name: 'What it costs' })
  const coupon = main.getByRole('region', { name: 'Coupon' })

  await page.goto('/checkout')
  await expect(costs).toContainText('Total₹2,999')
  await look()
  await coupon.getByLabel('Coupon code', { exact: true }).fill(` ${code.toLowerCase()} `)
  await coupon.getByRole('button', { name: 'Apply' }).click()

  await expect(coupon.getByRole('status')).toHaveText(
    `${code.toUpperCase()} takes ₹500 off your order.`,
  )
  await expect(costs).toContainText('Discount-₹500')
  await expect(costs).toContainText('Total₹2,499')
  await look()
  await main.getByRole('button', { name: 'Place order' }).click()
  // The page that pays it (#138), where the window of the stand-in for Razorpay asks for the total with the
  // discount. Then the page of the order (#135), whose sums keep the discount.
  await expect(page).toHaveURL(/\/orders\/[A-Z]{2}\d{4}-\d{5,}\/pay$/)
  await expect(
    page.frameLocator('iframe[title="Razorpay"]').getByText(/ asks for ₹2,499\.00\.$/),
  ).toBeVisible()
  const number = /[A-Z]{2}\d{4}-\d{5,}/.exec(page.url())![0]
  await page.goto(`/orders/${number}/confirmation`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Your order waits for its payment',
  )
  await expect(costs).toContainText('Discount-₹500')
  await expect(costs).toContainText('Total₹2,499')

  // The one use is taken: the next order of anybody is refused, with the reason.
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
  await page.goto('/checkout')
  await expect(costs).toContainText('Total₹2,999')
  await coupon.getByLabel('Coupon code', { exact: true }).fill(code)
  await coupon.getByRole('button', { name: 'Apply' }).click()
  await expect(coupon.getByRole('status')).toHaveText(
    `The coupon ${code.toUpperCase()} has been used as often as it may be.`,
  )
  await expect(costs).toContainText(
    'The coupon does not work on this order. Please remove it, or choose another one.',
  )
  await expect(main.getByRole('button', { name: 'Place order' })).toHaveAttribute(
    'aria-disabled',
    'true',
  )
  await look()
  await coupon.getByRole('button', { name: 'Remove' }).click()
  await expect(costs).not.toContainText('The coupon does not work')
  await expect(main.getByRole('button', { name: 'Place order' })).not.toHaveAttribute(
    'aria-disabled',
  )
}

/** The list counts the use, and the coupon is paused, which the history of changes keeps. */
async function seeItUsedAndPause(admin: Page, code: string) {
  const title = admin.getByRole('heading', { level: 1 })
  await admin.goto('/admin/coupons')
  // Used up, so in the group that checkout does not take: a row on a laptop, a card on a phone.
  const row = listed(admin.getByRole('main'), 'Checkout does not take these').filter({
    hasText: code.toUpperCase(),
  })
  await expect(row).toContainText('Used up')
  await expect(row).toContainText(isBesideThePage(admin) ? '1of 1' : '1 of 1 orders used it.')
  expect(await problemsOf(admin)).toEqual([])
  await row.getByRole('link', { name: `Open ${code.toUpperCase()}` }).click()
  await expect(title).toHaveText(code.toUpperCase())

  await admin.getByRole('button', { name: 'Pause the coupon' }).click()
  await expect(admin.getByRole('heading', { name: 'This coupon is paused' })).toBeVisible()
  await expect(admin.getByRole('button', { name: 'Let checkout take it again' })).toBeVisible()
  expect(await problemsOf(admin)).toEqual([])

  await admin.getByRole('link', { name: 'Everything done to this coupon' }).click()
  await expect(admin).toHaveURL(/\/admin\/audit\?subject=/)
  // The address changes before the page has come. A reload before then breaks off its loading.
  await expect(admin.getByText('Only what was done to one thing.')).toBeVisible()
  const entries = listed(admin.getByRole('main'), /^Changes of /)
  // An entry is written a moment after its change.
  await expect(async () => {
    await admin.reload()
    await expect(entries).toHaveCount(2, { timeout: 1000 })
  }).toPass()
  await expect(entries.nth(0)).toContainText('Coupon paused')
  await expect(entries.nth(1)).toContainText('Coupon added')
  await expect(entries.nth(1)).toContainText('₹500')
  expect(await problemsOf(admin)).toEqual([])
}
