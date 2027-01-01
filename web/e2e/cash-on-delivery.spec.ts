import type { Page } from '@playwright/test'
import { openArea } from './admin-frame'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { becomeShopper, post, postOnce, put } from './shopper'

const RULE = '/api/v1/admin/checkout/cash-on-delivery'

/** Through the API, because other tests expect the rule as a new shop has it unless they say otherwise. */
async function setRule(
  admin: Page,
  mostTotalPaise: number,
  openOrdersMost: number,
  feePaise: number,
) {
  const { version } = (await (await admin.request.get(RULE)).json()) as { version: number }
  await put(admin, `${RULE}?version=${version}`, { mostTotalPaise, openOrdersMost, feePaise })
}

/** As a new shop has it: up to ₹50,000, 2 orders at once, no fee. */
const asANewShopHasIt = (admin: Page) => setRule(admin, 5_000_000, 2, 0)

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('an admin sets the rule of cash, and the checkout charges its fee and says each limit in words', async ({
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
    await asANewShopHasIt(admin)
    await setTheRule(admin)
    expect(errors).toEqual([])
    await payInCash(page, admin, look)
  } finally {
    // The rule and the areas as a new shop has them, also when the test failed.
    await asANewShopHasIt(admin)
    await startAfresh(admin)
    await context.close()
  }
})

/** E1: ₹25,000, one order at a time and a fee of ₹49, on the page of admin. */
async function setTheRule(admin: Page) {
  await admin.goto('/admin')
  await openArea(admin, 'Cash on Delivery')
  await expect(admin.getByRole('heading', { level: 1 })).toHaveText('Cash on Delivery')
  const now = admin.getByRole('region', { name: 'The rule now' })
  await expect(now).toContainText(
    'Orders of up to ₹50,000 may be paid in cash. A shopper may have 2 orders on their way at once that they pay in cash. Paying in cash costs nothing more.',
  )
  expect(await problemsOf(admin)).toEqual([])

  // Look B of #428: the form is named itself, with one question for each number.
  const form = admin.getByRole('form', { name: 'Change the rule' })
  await form.getByLabel('Highest total in cash, in rupees', { exact: true }).fill('25,000')
  await form.getByLabel('Orders in cash at once', { exact: true }).fill('1')
  await form.getByLabel('Fee for paying in cash, in rupees', { exact: true }).fill('49')
  await form.getByRole('button', { name: 'Save', exact: true }).click()
  const question = admin.getByRole('alertdialog', { name: 'Change the rule of Cash on Delivery?' })
  await expect(question).toContainText('Now: Orders of up to ₹50,000 may be paid in cash.')
  await expect(question).toContainText(
    'After saving: Orders of up to ₹25,000 may be paid in cash. A shopper may have 1 order on its way at a time that they pay in cash. Paying in cash adds ₹49 to an order.',
  )
  expect(await problemsOf(admin)).toEqual([])
  await question.getByRole('button', { name: 'Save it' }).click()

  await expect(form.getByRole('status')).toHaveText(
    'Saved. Orders of up to ₹25,000 may be paid in cash. A shopper may have 1 order on its way at a time that they pay in cash. Paying in cash adds ₹49 to an order.',
  )
  await expect(now).toContainText('Orders of up to ₹25,000 may be paid in cash.')
  await expect(form.getByLabel('Orders in cash at once', { exact: true })).toHaveValue('1')
  expect(await problemsOf(admin)).toEqual([])
}

/** E2 to E5: one charger of ₹9,999 in cash, then another, which the limits stop. */
async function payInCash(page: Page, admin: Page, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `COD-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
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
  const pay = main.getByRole('group', { name: 'How you pay' })
  const costs = main.getByRole('region', { name: 'What it costs' })
  const cash = pay.getByRole('radio', { name: /Cash on Delivery/ })

  // E2: the fee is named before the choice, and is a line of its own once cash is chosen.
  await page.goto('/checkout')
  await expect(cash).toBeVisible()
  await expect(pay).toContainText(
    'Pay the courier when the parcel comes. ₹49 more for paying in cash.',
  )
  await expect(costs).toContainText('DeliveryFreeTotal₹9,999')
  await cash.check()
  await expect(costs).toContainText('DeliveryFreeCash on Delivery fee₹49Total₹10,048')
  await expect(costs).toContainText('You pay ₹10,048 in cash when the parcel comes.')
  await look()

  // E3: placed, at the total with the fee, which the page of the order shows as its own line (#135).
  await costs.getByRole('button', { name: 'Place order' }).click()
  await expect(page).toHaveURL(/\/orders\/[A-Z]{2}\d{4}-\d{5,}\/confirmation$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Thank you, your order is placed',
  )
  await expect(costs).toContainText('DeliveryFreeCash on Delivery fee₹49Total₹10,048')
  await expect(main).toContainText('You pay ₹10,048 in cash when the parcel comes.')
  await look()

  // E4: another charger, while that order is on its way and the most is one.
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
  await page.goto('/checkout')
  await expect(costs).toContainText('Total₹9,999')
  await expect(pay).toContainText(
    'You have 1 order on its way that you pay in cash, which is the most at once. Please pay online, or order again once one has come.',
  )
  await expect(cash).toHaveCount(0)
  await look()

  // E5: two orders at once, but no more than ₹5,000 in cash.
  await setRule(admin, 500_000, 2, 4_900)
  await page.reload()
  await expect(pay).toContainText('Cash on Delivery is for orders up to ₹5,000. Please pay online.')
  await expect(pay).not.toContainText('You have 1 order')
  await expect(cash).toHaveCount(0)
  await look()
}
