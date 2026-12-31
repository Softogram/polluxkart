import type { Page } from '@playwright/test'
import { listed, openArea, sendSearch, showFields } from './admin-frame'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('an admin finds an order, packs it with what its page says, and finds the orders of its shopper', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // The admin has the page that look() looks at. The shopper needs no look: #136 looks at their pages.
  const shopper = await browser.newPage()
  await becomeAdmin(page)
  try {
    await findAndLook(shopper, page, look)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await shopper.close()
  }
})

async function findAndLook(shopper: Page, admin: Page, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `AO-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

  // A shopper places one order online, which waits for its payment, then one in cash.
  await becomeShopper(shopper)
  await post(shopper, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  const place = async (cash: boolean) => {
    const main = shopper.getByRole('main')
    await post(shopper, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
    await shopper.goto('/checkout')
    if (cash) await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
    await main
      .getByRole('region', { name: 'What it costs' })
      .getByRole('button', { name: 'Place order' })
      .click()
    // An order paid online goes on to the page that pays it (#138), a cash order to its confirmation.
    await expect(shopper).toHaveURL(
      new RegExp(`/orders/${NUMBER.source}/${cash ? 'confirmation' : 'pay'}$`),
    )
    return NUMBER.exec(shopper.url())![0]
  }
  const online = await place(false)
  const cash = await place(true)

  // B1: the admin opens "Orders" from the menu, and searches the number of the order in cash.
  const main = admin.getByRole('main')
  await admin.goto('/admin')
  await openArea(admin, 'Orders')
  await expect(admin).toHaveURL(/\/admin\/orders$/)
  await expect(admin.getByRole('heading', { level: 1 })).toHaveText('Orders')
  // L2 of docs/design/test/issue-424-admin-orders-look.md: the tabs, the list shown marked.
  const tabs = main.getByRole('navigation', { name: 'Orders by where they stand' })
  await expect(tabs.getByRole('link', { name: 'All' })).toHaveAttribute('aria-current', 'page')
  await expect(tabs.getByRole('link', { name: /^To pack, \d+ waiting$/ })).toHaveAttribute(
    'href',
    '/admin/orders?sort=OLDEST&status=CONFIRMED',
  )
  await main.getByLabel('Order number').fill(cash)
  await main.getByRole('button', { name: 'Search' }).click()
  // The form sends its empty fields too.
  await expect(admin).toHaveURL(new RegExp(`/admin/orders\\?number=${cash}&`))
  // A row of the table on a laptop, a card on a phone (#424).
  const found = listed(main, /^Orders, /)
  await expect(found).toHaveCount(1)
  for (const text of [
    cash,
    'Confirmed',
    'Cash on Delivery, ₹9,999 to collect',
    `Zorvex ${own} Charger ${own}`,
    '₹9,999',
    '1 item',
  ])
    await expect(found.first()).toContainText(text)
  await expect(found.first()).not.toContainText('Priya')
  await look()

  // B2: the order's page, with everything to pack and send it, its packing (#149) and its cancel (#153).
  await found.first().getByRole('link', { name: cash }).click()
  await expect(admin).toHaveURL(new RegExp(`/admin/orders/${cash}$`))
  await expect(admin.getByRole('heading', { level: 1 })).toHaveText(`Order ${cash}`)
  // N1 and N3 of #424: the way of the order in cash, and what to do next in its box.
  await expect(main.getByRole('region', { name: 'Where the order stands' })).toContainText(
    'Placed, donePacked, nextShippedDeliveredPaid',
  )
  const next = main.getByRole('region', { name: 'Next step' })
  await expect(next).toContainText('Pack it')
  await expect(next.getByRole('button')).toHaveText(['Mark as packed'])
  await expect(main.getByRole('region', { name: 'If it must stop' })).toContainText(
    'It was to be paid in cash on delivery, so nothing goes back.',
  )
  await expect(main).toContainText('PaymentCash on Delivery, ₹9,999 to collect')
  await expect(main).toContainText('Promised2 to 4 days from the day of the order')
  await expect(main.getByRole('region', { name: 'What was ordered' })).toContainText(
    `Charger ${own}`,
  )
  await expect(main.getByRole('region', { name: 'What it costs' })).toContainText('Total₹9,999')
  const deliverTo = main.getByRole('region', { name: 'Deliver to' })
  await expect(deliverTo).toContainText('Priya Sharma')
  await expect(deliverTo).toContainText('Flat 4B, Lotus')
  await expect(deliverTo).toContainText('98765 43210')
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText(
    'Placed by the shopper',
  )
  await expect(main.getByRole('button')).toHaveText(['Mark as packed', 'Cancel this order'])
  await look()

  // B3: from the order to the account, and from the account to its orders, the newest first.
  await main.locator('dd a[href^="/admin/users/"]').click()
  await expect(admin).toHaveURL(/\/admin\/users\/[0-9a-f-]{36}$/)
  await main.getByRole('link', { name: 'Orders of this account' }).click()
  await expect(admin).toHaveURL(/\/admin\/orders\?shopper=[0-9a-f-]{36}$/)
  await expect(main).toContainText('The orders of ')
  const theirs = listed(main, /^Orders, /)
  await expect(theirs).toHaveCount(2)
  await expect(theirs.nth(0)).toContainText(cash)
  await expect(theirs.nth(1)).toContainText(online)
  await expect(theirs.nth(1)).toContainText('Waiting for payment')
  await look()

  // B4: what waits to be packed among them, the oldest first: the order in cash, and not the one online.
  // L3: on a phone the filters stand behind "Filters", and end with "Show the orders".
  await showFields(admin, 'Filters')
  await look()
  await main.getByLabel('Status').selectOption('CONFIRMED')
  await main.getByLabel('Order', { exact: true }).selectOption('OLDEST')
  await sendSearch(admin, 'Show the orders')
  // The hidden field kept the account.
  await expect(admin).toHaveURL(/\/admin\/orders\?shopper=[0-9a-f-]{36}&/)
  await expect(admin).toHaveURL(/&status=CONFIRMED&/)
  await expect(admin).toHaveURL(/&sort=OLDEST$/)
  await expect(main).toContainText('One order, the oldest first')
  await expect(listed(main, /^Orders, /)).toHaveCount(1)
  await expect(listed(main, /^Orders, /).first()).toContainText(cash)

  // B5: the shopper learns nothing at either address of admins. The list streams its loading boxes with status
  // 200 before the API's refusal turns it into "not found" (#136); the page of one order has none, so it is 404.
  for (const [address, status] of [
    ['/admin/orders', 200],
    [`/admin/orders/${cash}`, 404],
  ] as const) {
    const answer = await shopper.goto(address)
    expect(answer!.status()).toBe(status)
    await expect(shopper.getByRole('main')).toContainText('We could not find this page')
    await expect(shopper.locator('body')).not.toContainText(cash)
    await expect(shopper.locator('body')).not.toContainText('Priya')
  }
}
