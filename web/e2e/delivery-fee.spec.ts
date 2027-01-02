import type { Page } from '@playwright/test'
import { openArea } from './admin-frame'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { becomeShopper, patch, post, postOnce, put } from './shopper'

const RULE = '/api/v1/admin/checkout/delivery-fee'

/** As a new shop has it: free delivery for every order. Through the API, because other tests expect it. */
async function freeDelivery(admin: Page) {
  const { version } = (await (await admin.request.get(RULE)).json()) as { version: number }
  await put(admin, `${RULE}?version=${version}`, { feePaise: 0, freeFromPaise: null })
}

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('an admin sets a delivery fee, and the checkout shows it before the shopper orders, and drops it from the value on', async ({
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
    await freeDelivery(admin)
    await setTheFee(admin)
    expect(errors).toEqual([])
    await checkOut(page, admin, look)
  } finally {
    // The rule and the areas as a new shop has them, also when the test failed.
    await freeDelivery(admin)
    await startAfresh(admin)
    await context.close()
  }
})

/** ₹49, and free from ₹1,500, on the page of admin. */
async function setTheFee(admin: Page) {
  await admin.goto('/admin')
  await openArea(admin, 'Delivery fee')
  await expect(admin.getByRole('heading', { level: 1 })).toHaveText('Delivery fee')
  const now = admin.getByRole('region', { name: 'The rule now' })
  await expect(now).toContainText('Delivery is free for every order.')
  expect(await problemsOf(admin)).toEqual([])

  // Look B of #428: one question at a time, and "Free delivery from" only after "Yes, from this much".
  const form = admin.getByRole('form', { name: 'Change the rule' })
  await form.getByLabel('Delivery fee in rupees', { exact: true }).fill('49')
  await form.getByRole('radio', { name: 'Yes, from this much' }).check()
  await form.getByLabel('Free delivery from, in rupees', { exact: true }).fill('1,500')
  await form.getByRole('button', { name: 'Save', exact: true }).click()
  const question = admin.getByRole('alertdialog', { name: 'Change the delivery fee?' })
  await expect(question).toContainText('Now: Delivery is free for every order.')
  await expect(question).toContainText(
    'After saving: Orders below ₹1,500 pay ₹49 for delivery. Orders of ₹1,500 or more are delivered free.',
  )
  expect(await problemsOf(admin)).toEqual([])
  await question.getByRole('button', { name: 'Save it' }).click()

  await expect(form.getByRole('status')).toHaveText(
    'Saved. Orders below ₹1,500 pay ₹49 for delivery. Orders of ₹1,500 or more are delivered free.',
  )
  await expect(now).toContainText('Orders below ₹1,500 pay ₹49 for delivery.')
  await expect(form.getByLabel('Delivery fee in rupees', { exact: true })).toHaveValue('49')
  expect(await problemsOf(admin)).toEqual([])
}

/** One charger of ₹999 pays the fee; two come to ₹1,998, more than ₹1,500, and are delivered free. */
async function checkOut(page: Page, admin: Page, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `FEE-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 99_900,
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
  const costs = page.getByRole('main').getByRole('region', { name: 'What it costs' })

  await page.goto('/checkout')
  await expect(costs).toContainText(
    'Delivery₹49Free delivery on orders of ₹1,500 or more.Total₹1,048',
  )
  await look()

  await patch(page, `/api/v1/cart/items/${sku!.id}`, { quantity: 2 })
  await page.reload()
  await expect(costs).toContainText(
    'DeliveryFreeFree delivery on orders of ₹1,500 or more.Total₹1,998',
  )
  await look()
}
