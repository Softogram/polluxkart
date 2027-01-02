import type { Page } from '@playwright/test'
import { SHOP_NAME } from '../src/lib/shop'
import { AREAS, importSample, NOTHING, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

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

// The browser says so when the shop refuses an order for its changed price, which the test asks for.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('a shopper checks out with the keyboard alone, sees every amount, and places the order', async ({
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
    await startAfresh(admin)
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
  const place = costs.getByRole('button', { name: 'Place order' })
  await expect(place).toBeDisabled()
  await look()

  // Back home, where nothing stops the order. Meanwhile an admin raises the price, which this page does not know.
  await goByKeyboard(main.getByRole('radio', { name: /3 Lake View/ }), browserName)
  await page.keyboard.press('ArrowUp')
  await page.keyboard.press('ArrowUp')
  await expect(home).toBeChecked()
  await expect(costs).toContainText('Total₹19,998')
  await expect(place).toBeEnabled()
  await charger.changePrice(1_099_900)

  // The API refuses the old total. The page asks for a fresh quote and names both totals.
  await goByKeyboard(place, browserName)
  await page.keyboard.press('Enter')
  await expect(costs).toContainText(
    'The total changed from ₹19,998 to ₹21,998 since you looked. Please check your order and place it again.',
  )
  await expect(costs).toContainText('Total₹21,998')
  await look()

  // The keyboard is still on the button, which a disabled button would have dropped, and the second press places
  // the order at the new total. Then the page that pays it (#138), where the window of the stand-in for Razorpay
  // asks for that total. Escape closes the window, as it does Razorpay's own, and the page says so.
  await expect(place).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL(/\/orders\/[A-Z]{2}\d{4}-\d{5,}\/pay$/)
  const paying = page.frameLocator('iframe[title="Razorpay"]')
  await expect(paying.getByText(`${SHOP_NAME} asks for ₹21,998.00.`)).toBeVisible()
  await paying.getByRole('button', { name: 'Close' }).press('Escape')
  await expect(page.locator('iframe[title="Razorpay"]')).toHaveCount(0)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('You closed the payment window')
  await expect(page.getByRole('heading', { level: 1 })).toBeFocused()
  await expect(main.getByRole('button', { name: 'Pay ₹21,998' })).toBeVisible()
  await look()

  // The page of the order (#135) says that it waits for its payment.
  const number = /[A-Z]{2}\d{4}-\d{5,}/.exec(page.url())![0]
  await page.goto(`/orders/${number}/confirmation`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Your order waits for its payment',
  )
  await expect(main.getByRole('region', { name: 'What it costs' })).toContainText('Total₹21,998')
  await expect(main).toContainText('When your payment is through, we send you an email.')
  await look()

  // The ordered lines left the cart.
  await page.goto('/cart')
  await expect(main.getByRole('heading', { name: 'Your cart is empty' })).toBeVisible()
}

// Found while building #454: a name without a space, as long as the catalog allows, made the checkout wider than a
// phone, and its column of lines lay over "Place order", which could not be pressed. Every page of the shopper breaks
// such a name inside the screen.
test('a product whose long name has no space is bought on a phone like any other', async ({
  page,
  look,
  browser,
}) => {
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    const own = ownLetters()
    await onlyEverywhereElse(admin, {
      rule: 'IN_DAYS',
      fewestDays: 2,
      mostDays: 4,
      cashOnDelivery: true,
    })
    const name = `Cable${own}`.padEnd(120, 'x')
    const cable = await sell(admin, {
      name,
      modelNumber: `UC-${own}`,
      category: `Cables ${own}`,
      brand: `Zorvex ${own}`,
      pricePaise: 50_000,
    })
    const product = await admin.request.get(`/api/v1/admin/catalog/products/${cable.id}`)
    const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
    await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

    await becomeShopper(page)
    await post(page, '/api/v1/me/addresses', address('UTTAR_PRADESH', '999001', 'Flat 4B, Lotus'))
    await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
    const main = page.getByRole('main')
    await page.goto('/cart')
    await expect(main).toContainText(name)
    await look()

    await page.goto('/checkout')
    await expect(main.getByRole('listitem').filter({ hasText: name })).toBeVisible()
    await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
    const place = main
      .getByRole('region', { name: 'What it costs' })
      .getByRole('button', { name: 'Place order' })
    await expect(place).not.toHaveAttribute('aria-disabled', 'true')
    await look()
    // Pressed where a thumb would press it: nothing else may lie over it.
    await place.click({ timeout: 10_000 })

    await expect(page).toHaveURL(/\/orders\/[A-Z]{2}\d{4}-\d{5,}\/confirmation$/)
    await expect(main).toContainText(name)
    await look()
    const number = /[A-Z]{2}\d{4}-\d{5,}/.exec(page.url())![0]
    await page.goto(`/account/orders/${number}`)
    await expect(main).toContainText(name)
    await look()
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})
