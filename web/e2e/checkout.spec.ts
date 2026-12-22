import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import type { Page } from '@playwright/test'
import { becomeAdmin, COMMANDS } from './authenticator'
import { goByKeyboard } from './keyboard'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce, put, remove } from './shopper'

/** The made-up pincodes of `make pincodes`: 999001 in a city of Uttar Pradesh, 999021 in Goa, 999011 in Ladakh. */
const SAMPLE = fileURLToPath(new URL('../../infra/compose/sample-pincodes.csv', import.meta.url))
const AREAS = '/api/v1/admin/inventory/delivery-areas'
const NOTHING = { states: [], districts: [], pincodes: [], circles: [] }

interface Listed {
  id: string
  everywhereElse: boolean
  version: number
}

const areasOf = async (admin: Page) =>
  ((await (await admin.request.get(AREAS)).json()) as { items: Listed[] }).items

/** Only Everywhere else, with this promise. The areas are the shop's, so the test puts them back at its end. */
async function onlyEverywhereElse(admin: Page, promise: object) {
  for (const area of await areasOf(admin)) {
    if (!area.everywhereElse) await remove(admin, `${AREAS}/${area.id}?version=${area.version}`)
  }
  const rest = (await areasOf(admin)).find((area) => area.everywhereElse)!
  await put(admin, `${AREAS}/${rest.id}?version=${rest.version}`, {
    name: 'Everywhere else',
    parts: NOTHING,
    cashOnDelivery: false,
    ...promise,
  })
}

const address = (state: string, pincode: string, line1: string) => ({
  name: 'Priya Sharma',
  phone: '9876543210',
  line1,
  line2: '',
  landmark: '',
  city: 'Sample Town',
  state,
  pincode,
})

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  execFileSync('python3', [COMMANDS, 'pincodes', SAMPLE], { stdio: 'ignore' })
})

test('a shopper checks out with the keyboard alone, and sees every amount before they order', async ({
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
    await checkOut(page, admin, look, browserName)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await onlyEverywhereElse(admin, { rule: 'NOT_DECIDED' })
    await admin.close()
  }
})

async function checkOut(page: Page, admin: Page, look: () => Promise<void>, browserName: string) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, { rule: 'IN_DAYS', fewestDays: 5, mostDays: 7 })
  await post(admin, AREAS, {
    name: 'Sample city',
    parts: { ...NOTHING, circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15_000 }] },
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 2,
    cashOnDelivery: true,
  })
  await post(admin, AREAS, {
    name: 'Ladakh',
    parts: { ...NOTHING, states: ['LADAKH'] },
    rule: 'NOT_DELIVERED',
    cashOnDelivery: false,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `CH-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

  await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', address('UTTAR_PRADESH', '999001', 'Flat 4B, Lotus'))
  await post(page, '/api/v1/me/addresses', address('GOA', '999021', '12 Beach Road'))
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 2 })
  const main = page.getByRole('main')
  const costs = main.getByRole('region', { name: 'What it costs' })
  const home = main.getByRole('radio', { name: /Flat 4B, Lotus/ })
  const beach = main.getByRole('radio', { name: /12 Beach Road/ })
  const cash = main.getByRole('radio', { name: /Cash on Delivery/ })

  // From the cart to the checkout.
  await page.goto('/cart')
  await goByKeyboard(main.getByRole('link', { name: 'Go to checkout' }), browserName)
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL(/\/checkout$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Checkout')

  // Two at Rs 9,999 and 18%, inside Uttar Pradesh: CGST and SGST of the tax engine, worked out in the test plan.
  await expect(costs).toContainText('Total₹19,998')
  await expect(costs).toContainText('Inclusive of GST: CGST ₹1,525.27 and SGST ₹1,525.27.')
  await expect(costs).toContainText('DeliveryFree')
  await expect(costs).toContainText('Delivery to Sample North, Uttar Pradesh in 2 days.')
  await expect(home).toBeChecked()
  await expect(main.getByRole('listitem').filter({ hasText: `Charger ${own}` })).toContainText(
    'Quantity 2 at ₹9,999 each',
  )
  await look()

  // To Goa, in another state: IGST, the days of Everywhere else, and no cash.
  await goByKeyboard(home, browserName)
  await page.keyboard.press('ArrowDown')
  await expect(beach).toBeChecked()
  await expect(costs).toContainText('Inclusive of GST: IGST ₹3,050.54.')
  await expect(costs).toContainText('Delivery to Sample Coast, Goa in 5 to 7 days.')
  await expect(cash).toHaveCount(0)
  await expect(page).toHaveURL(/\?address=[0-9a-f-]{36}$/)

  // Back home, where admins offer cash, and it is chosen.
  await page.keyboard.press('ArrowUp')
  await expect(home).toBeChecked()
  await expect(cash).toBeVisible()
  await goByKeyboard(main.getByRole('radio', { name: /Pay online/ }), browserName)
  await page.keyboard.press('ArrowDown')
  await expect(cash).toBeChecked()
  await expect(costs).toContainText('You pay ₹19,998 in cash when the parcel comes.')
  await expect(page).toHaveURL(/&pay=cash$/)
  await look()

  // A reload keeps both choices.
  await page.reload()
  await expect(cash).toBeChecked()
  await expect(home).toBeChecked()
  await expect(costs).toContainText('You pay ₹19,998 in cash when the parcel comes.')

  // A new address, from the checkout and back to it, where it is chosen and says what stops the order.
  await goByKeyboard(main.getByRole('link', { name: 'Add a new address' }), browserName)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Add an address')
  const form = page.getByRole('main')
  await form.getByLabel('Full name').fill('Priya Sharma')
  await form.getByLabel('Mobile number').fill('9876543210')
  await form.getByLabel('Flat, house number, building').fill('3 Lake View')
  await form.getByLabel('Pincode').fill('999011')
  await form.getByLabel('State').selectOption('LADAKH')
  await form.getByLabel('Town or city').fill('Sample Hills')
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL(/\/checkout\?address=[0-9a-f-]{36}$/)
  await expect(main.getByRole('radio', { name: /3 Lake View/ })).toBeChecked()
  await expect(costs).toContainText(
    'Before you can orderWe do not deliver to Sample Hills yet. Please choose another address.',
  )
  await look()
}
