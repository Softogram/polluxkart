import type { Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import {
  aCourier,
  dayAfter,
  dayInWords,
  invoicesCanBeIssued,
  onSale,
  ordered,
  todayInIndia,
  type Courier,
} from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

// B2 asks for the refusal of a record of the cash that another tab made first, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/**
 * The rows B1 and B2 of docs/design/test/issue-150-mark-delivered-and-cash-collected.md, and B1 of
 * docs/design/test/issue-455-day-of-delivery.md: the day of the delivery, in the dialog, the email and both pages.
 */
test('an admin marks a shipped order delivered and records its cash, the shopper is told, and a record from another tab is told apart', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // A context of its own, because axe looks only at pages of one.
  const context = await browser.newContext()
  const shopper = await context.newPage()
  const errors = errorsOf(shopper)
  await becomeAdmin(page)
  try {
    await invoicesCanBeIssued(page)
    const own = ownLetters()
    const sku = await onSale(page, own)
    const courier = await aCourier(page, `Swift ${own}`)
    await deliverAndRecord(shopper, page, sku, courier, own, look)
    await recordedInAnotherTab(shopper, page, sku, courier, own, look)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

/** A new shopper's order in cash, packed and shipped by the admin's addresses. */
async function shipped(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  tracking: string,
) {
  const placed = await ordered(shopper, sku)
  await postOnce(admin, `/api/v1/admin/orders/${placed.number}/packing`, { from: 'CONFIRMED' })
  await postOnce(admin, `/api/v1/admin/orders/${placed.number}/shipment`, {
    from: 'PACKED',
    courierId: courier.id,
    trackingNumber: tracking,
  })
  return placed
}

// B1: marked delivered, then its cash recorded; the page, the email and the shopper's page say so.
async function deliverAndRecord(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const tracking = `AWB ${own}/1`
  const { email, number } = await shipped(shopper, admin, sku, courier, tracking)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  const payment = main.getByRole('definition').filter({ hasText: 'Cash on Delivery' })
  await expect(payment).toHaveText('Cash on Delivery, ₹9,999 to collect')
  // Look B (#424): the next step, the other steps, then the papers at the right.
  // The parcel is on its way, so its box offers to correct the tracking number (#453).
  await expect(main.getByRole('button')).toHaveText([
    'Mark as delivered',
    'Record as come back',
    /^Download invoice/,
    'Correct the tracking number',
  ])

  const before = todayInIndia()
  await main.getByRole('button', { name: 'Mark as delivered' }).click()
  const delivering = admin.getByRole('alertdialog', { name: `Mark order ${number} as delivered?` })
  await expect(delivering).toContainText(
    'The shopper gets an email that it was delivered on that day.',
  )
  await expect(delivering).toContainText('The courier collects ₹9,999 in cash.')
  // The day of the delivery, today in India first, and no day before the one on which it left (#455).
  const day = delivering.getByLabel('Delivered on')
  const today = await day.inputValue()
  expect([before, todayInIndia()]).toContain(today)
  await expect(day).toHaveAttribute('max', today)
  expect((await day.getAttribute('min'))! <= today).toBe(true)
  await look()
  // A day to come is refused under the field, and nothing goes.
  await day.fill(dayAfter(today))
  await delivering.getByRole('button', { name: 'Mark as delivered' }).click()
  await expect(delivering).toContainText(
    'This day has not come yet. Please give today or an earlier day.',
  )
  await expect(day).toHaveAttribute('aria-invalid', 'true')
  await expect(standing).toContainText('Shipped')
  await look()
  await day.fill(today)
  await delivering.getByRole('button', { name: 'Mark as delivered' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'delivered' })).toHaveText(
    'The order is delivered.',
  )
  await expect(delivering).toBeHidden()
  await expect(standing).toContainText('Delivered')
  await expect(main.getByRole('region', { name: 'The parcel' })).toContainText(
    `Delivered by ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(payment).toHaveText('Cash on Delivery, ₹9,999 to come from the courier')
  // Delivered now, so within its days for a return (#151).
  await expect(main.getByRole('button')).toHaveText([
    'Record the cash',
    'Record a return asked for',
    /^Download invoice/,
  ])
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText('Delivered by')
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText(
    `Reached the shopper on ${dayInWords(today)}, as the courier said.`,
  )
  await look()

  await main.getByRole('button', { name: 'Record the cash' }).click()
  const recording = admin.getByRole('alertdialog', { name: `Record the cash of order ${number}?` })
  await expect(recording).toContainText('once the courier has paid the shop ₹9,999')
  await look()
  await recording.getByRole('button', { name: 'Record the cash' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'cash' })).toHaveText(
    'The cash is recorded.',
  )
  await expect(recording).toBeHidden()
  await expect(payment).toContainText('Cash on Delivery, collected')
  await expect(payment).toContainText('Recorded by ')
  await expect(main.getByRole('button')).toHaveText([
    'Record a return asked for',
    /^Download invoice/,
  ])
  await look()

  // The account's, the order's, the parcel's and the delivery's, the newest first.
  const [delivered] = await emailsTo(email, 4)
  expect(delivered!.Subject).toBe(`Your order ${number} was delivered`)
  // The day that the admin gave, without a time (#455).
  expect(delivered!.Text).toContain(`Your order ${number} was delivered on ${dayInWords(today)}.`)
  expect(delivered!.Text).toContain(`/account/orders/${number}`)
  expect(delivered!.Text).not.toContain('in cash')

  await shopper.goto(`/account/orders/${number}`)
  await expect(shopper.getByRole('region', { name: 'What happened' })).toContainText(
    `Delivered on ${dayInWords(today)}`,
  )
  await expect(shopper.getByRole('region', { name: 'The parcel' })).toContainText(
    `Delivered by ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(shopper.getByRole('main')).toContainText('Paid in cash on delivery.')
  await expect(shopper.getByRole('main')).not.toContainText('you pay')
  expect(await problemsOf(shopper)).toEqual([])
}

// B2: another tab recorded the cash while this page still offered it.
async function recordedInAnotherTab(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { number } = await shipped(shopper, admin, sku, courier, `AWB ${own}/2`)
  await postOnce(admin, `/api/v1/admin/orders/${number}/delivery`, {
    from: 'SHIPPED',
    deliveredOn: todayInIndia(),
  })
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await expect(main.getByRole('button', { name: 'Record the cash' })).toBeVisible()
  await postOnce(admin, `/api/v1/admin/orders/${number}/cash-collection`, {})

  await main.getByRole('button', { name: 'Record the cash' }).click()
  const recording = admin.getByRole('alertdialog', { name: `Record the cash of order ${number}?` })
  await recording.getByRole('button', { name: 'Record the cash' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody recorded the cash of this order already.',
  )
  await expect(recording).toBeHidden()
  // The page loaded the order again: the cash recorded by the other tab, and nothing more to press.
  const payment = main.getByRole('definition').filter({ hasText: 'Cash on Delivery' })
  await expect(payment).toContainText('Cash on Delivery, collected')
  await expect(payment).toContainText('Recorded by ')
  await expect(main.getByRole('button')).toHaveText([
    'Record a return asked for',
    /^Download invoice/,
  ])
  await look()
}
