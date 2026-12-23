import type { Locator, Page } from '@playwright/test'
import type { components } from '@/lib/api/schema'
import { formatPaise } from '@/lib/format'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

type Summary = components['schemas']['AdminOrderSummaryView']
type Period = Summary['placedToday']

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const SUMMARY = '/api/v1/admin/orders/summary'

const orders = (count: number) =>
  `${count.toLocaleString('en-IN')} ${count === 1 ? 'order' : 'orders'}`

/** The numbers as the API counts them at this moment. Nothing else runs while a browser test does. */
const summaryOf = async (admin: Page) =>
  (await (await admin.request.get(SUMMARY)).json()) as Summary

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('an order placed in cash is counted on the dashboard at once, and each number opens the list that holds it', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const shopper = await browser.newPage()
  await becomeAdmin(page)
  try {
    await countAndLook(shopper, page, look)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await shopper.close()
  }
})

async function countAndLook(shopper: Page, admin: Page, look: () => Promise<void>) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `DB-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
  await becomeShopper(shopper)
  await post(shopper, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })

  // E1: the dashboard as the admin finds it, whatever the other tests left in the shop.
  const main = admin.getByRole('main')
  const before = await summaryOf(admin)
  await admin.goto('/admin')
  await expectTheNumbers(main, before)
  await expect(main.getByRole('region', { name: 'Low stock' })).toContainText(
    'A version runs low when',
  )
  await look()

  // A shopper places an order in cash through the shop's own pages.
  await post(shopper, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
  await shopper.goto('/checkout')
  await shopper
    .getByRole('main')
    .getByRole('radio', { name: /Cash on Delivery/ })
    .check()
  await shopper
    .getByRole('main')
    .getByRole('region', { name: 'What it costs' })
    .getByRole('button', { name: 'Place order' })
    .click()
  await expect(shopper).toHaveURL(/\/orders\/[A-Z]{2}\d{4}-\d{5,}\/confirmation$/)
  const number = NUMBER.exec(shopper.url())![0]
  const placed = await shopper.request.get(`/api/v1/orders/${number}`)
  const { totalPaise } = (await placed.json()) as { totalPaise: number }

  // One more to pack, in cash, with exactly its total more to collect, and one more placed today.
  await admin.reload()
  const toPack = main.getByRole('region', { name: 'Waiting to be packed' })
  await expect(
    toPack.getByRole('link', { name: orders(before.toPack.orders + 1) }),
  ).toHaveAttribute('href', '/admin/orders?sort=OLDEST&status=CONFIRMED')
  await expect(
    toPack.getByRole('link', { name: `${before.toPack.inCash + 1} paid in cash` }),
  ).toBeVisible()
  await expect(toPack).toContainText(
    `${formatPaise(before.toPack.cashToCollectPaise + totalPaise)} to collect`,
  )
  const after = await summaryOf(admin)
  // Unless midnight in India came between the two readings, which starts a new day.
  if (after.placedToday.from === before.placedToday.from) {
    await expect(
      main
        .getByRole('region', { name: 'Placed today' })
        .getByRole('link', { name: orders(before.placedToday.orders + 1) }),
    ).toBeVisible()
    await expect(main.getByRole('region', { name: 'Placed today' })).toContainText(
      formatPaise(before.placedToday.totalPaise + totalPaise),
    )
  }
  await expectTheNumbers(main, after)
  await look()

  // E2: the confirmed orders of today, the newest first: the shopper's order at the top, as many as the row says.
  const confirmed = after.placedToday.byStatus.find(({ status }) => status === 'CONFIRMED')!
  await main
    .getByRole('region', { name: 'Placed today' })
    .getByRole('link', { name: 'Confirmed' })
    .click()
  const { from, to } = after.placedToday
  await expect(admin).toHaveURL(`/admin/orders?from=${from}&status=CONFIRMED&to=${to}`)
  await expect(main).toContainText(`${listCount(confirmed.orders)}, the newest first`)
  await expect(main.getByRole('table').getByRole('row').nth(1)).toContainText(number)

  // And the number to pack opens the confirmed orders, the oldest first, as many as it says.
  await admin.goBack()
  await main
    .getByRole('region', { name: 'Waiting to be packed' })
    .getByRole('link', { name: orders(after.toPack.orders) })
    .click()
  await expect(admin).toHaveURL('/admin/orders?sort=OLDEST&status=CONFIRMED')
  await expect(main).toContainText(`${listCount(after.toPack.orders)}, the oldest first`)
}

/** As the list of orders says how many it holds. */
const listCount = (count: number) =>
  count === 1 ? 'One order' : `${count.toLocaleString('en-IN')} orders`

/** Every number of the three tiles of orders is the API's, as a link to its list where there is one. */
async function expectTheNumbers(main: Locator, summary: Summary) {
  const toPack = main.getByRole('region', { name: 'Waiting to be packed' })
  if (summary.toPack.orders === 0) {
    await expect(toPack).toContainText('No order waits to be packed.')
  } else {
    await expect(toPack.getByRole('link', { name: orders(summary.toPack.orders) })).toBeVisible()
    await expect(toPack).toContainText(
      summary.toPack.inCash === 0
        ? 'None of them is paid in cash.'
        : `${summary.toPack.inCash.toLocaleString('en-IN')} paid in cash${formatPaise(summary.toPack.cashToCollectPaise)} to collect`,
    )
  }
  await expectThePeriod(main.getByRole('region', { name: 'Placed today' }), summary.placedToday)
  await expectThePeriod(
    main.getByRole('region', { name: 'Placed in the last 7 days' }),
    summary.placedInSevenDays,
  )
}

async function expectThePeriod(tile: Locator, period: Period) {
  if (period.orders === 0) {
    await expect(tile).toContainText('No order was placed')
    await expect(tile.getByRole('table')).toHaveCount(0)
    return
  }
  await expect(tile.getByRole('link', { name: orders(period.orders) })).toHaveAttribute(
    'href',
    `/admin/orders?from=${period.from}&to=${period.to}`,
  )
  await expect(tile).toContainText(formatPaise(period.totalPaise))
  // The row of the headings, and one for each status.
  await expect(tile.getByRole('row')).toHaveCount(period.byStatus.length + 1)
  for (const [index, { orders: count, totalPaise }] of period.byStatus.entries()) {
    await expect(tile.getByRole('row').nth(index + 1)).toContainText(
      `${count.toLocaleString('en-IN')}${formatPaise(totalPaise)}`,
    )
  }
}
