import type { Browser, Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo, pageIn } from './inbox'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD, post, postOnce } from './shopper'

const ORDER_PAGE = /\/orders\/[A-Z]{2}\d{4}-\d{5,}\/confirmation$/
const OWN_PAGE = /\/account\/orders\/[A-Z]{2}\d{4}-\d{5,}$/

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('a shopper lands on the page of their order after placing it, and gets its email, and nobody else sees it', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    await orderAndLookBack(page, admin, look, browser)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})

async function orderAndLookBack(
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
    modelNumber: `OC-${own}`,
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
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 2 })
  const main = page.getByRole('main')

  // B1: placed in cash on the checkout page, and then the page of the order, from the order itself.
  await page.goto('/cart')
  await page.goto('/checkout')
  await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
  const checkout = main.getByRole('region', { name: 'What it costs' })
  await expect(checkout).toContainText('You pay ₹19,998 in cash when the parcel comes.')
  await checkout.getByRole('button', { name: 'Place order' }).click()
  await expect(page).toHaveURL(ORDER_PAGE)
  const number = /[A-Z]{2}\d{4}-\d{5,}/.exec(page.url())![0]
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Thank you, your order is placed',
  )
  await expect(main).toContainText(`Your order number is ${number}, placed on `)
  await expect(main).toContainText('You pay ₹19,998 in cash when the parcel comes.')
  await expect(main).toContainText('We deliver it in 2 to 4 days.')
  await expect(
    main
      .getByRole('region', { name: 'What you ordered' })
      .getByRole('listitem')
      .filter({ hasText: `Charger ${own}` }),
  ).toContainText('Quantity 2 at ₹9,999 each₹19,998')
  const costs = main.getByRole('region', { name: 'What it costs' })
  await expect(costs).toContainText('2 items₹19,998DeliveryFreeTotal₹19,998')
  await expect(costs).toContainText('Inclusive of GST: CGST ₹1,525.27 and SGST ₹1,525.27.')
  await expect(main.getByRole('region', { name: 'Deliver to' })).toContainText(
    'Priya SharmaFlat 4B, LotusSample Town 999001Uttar PradeshPhone 98765 43210',
  )
  await look()

  // B3: the back button leads to the page before the checkout, and not to a checkout whose cart is empty.
  await page.goBack()
  await expect(page).toHaveURL(/\/cart$/)
  await expect(main.getByRole('heading', { name: 'Your cart is empty' })).toBeVisible()

  // B2: one email, with the number, which leads to the order's own page (#136). The first one confirmed the address.
  const [placed] = await emailsTo(email, 2)
  expect(placed!.Subject).toBe(`Your order ${number} is placed`)
  expect(placed!.Text).toContain(`Your order number is ${number}. You pay ₹19,998 in cash`)
  expect(placed!.Text).toMatch(
    // The fake inbox ends each line with \r\n, as email does.
    new RegExp(
      `\\n- Zorvex ${own} Charger ${own}(, [^:\\r\\n]+)?: 2 at ₹9,999 each, ₹19,998\\r?\\n`,
    ),
  )
  const linked = pageIn(placed!)
  expect(linked).toBe(`/account/orders/${number}`)

  // B4: another shopper gets the page "not found", and nothing of the order.
  const other = await browser.newContext()
  try {
    const stranger = await other.newPage()
    await becomeShopper(stranger)
    const answer = await stranger.goto(linked)
    expect(answer!.status()).toBe(404)
    await expect(stranger.getByRole('main')).toContainText('We could not find this page')
    await expect(stranger.locator('body')).not.toContainText(number)
    await expect(stranger.locator('body')).not.toContainText('Priya')
  } finally {
    await other.close()
  }

  // B5 and B6 of #136: from the email, signed out: sign in, and then the order's own page.
  const away = await browser.newContext()
  try {
    const visitor = await away.newPage()
    await visitor.goto(linked)
    await expect(visitor).toHaveURL(/\/login\?next=/)
    await visitor.getByLabel('Email address').fill(email)
    await visitor.getByLabel('Password', { exact: true }).fill(PASSWORD)
    await visitor.keyboard.press('Enter')
    await expect(visitor).toHaveURL(OWN_PAGE)
    await expect(visitor.getByRole('heading', { level: 1 })).toHaveText(`Order ${number}`)
    await expect(visitor.getByRole('main')).toContainText(
      'Cash on Delivery: you pay ₹19,998 when the parcel comes.',
    )
  } finally {
    await away.close()
  }
}
