import type { Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import {
  aCourier,
  invoicesCanBeIssued,
  onSale,
  ordered,
  orderedOnline,
  type Courier,
} from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

// B3 asks for the refusal of a parcel that another tab recorded first, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1, B2 and B3 of docs/design/test/issue-152-returned-to-origin.md. */
test('an admin records a parcel that came back, the money goes back once, the shopper is told, and a record from another tab is told apart', async ({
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
    await paidOnlineAndWrittenOff(shopper, page, sku, courier, own, look)
    await inCashAndAllBack(shopper, page, sku, courier, own, look)
    await recordedInAnotherTab(shopper, page, sku, courier, own, look)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

/** Packed and shipped by the admin's addresses. */
async function ship(admin: Page, number: string, courier: Courier, tracking: string) {
  await postOnce(admin, `/api/v1/admin/orders/${number}/packing`, { from: 'CONFIRMED' })
  await postOnce(admin, `/api/v1/admin/orders/${number}/shipment`, {
    from: 'PACKED',
    courierId: courier.id,
    trackingNumber: tracking,
  })
}

// B1: paid online, its one unit written off with a note; one refund, a credit note, and the shopper is told.
async function paidOnlineAndWrittenOff(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const tracking = `AWB ${own}/1`
  const { email, number } = await orderedOnline(shopper, sku)
  await ship(admin, number, courier, tracking)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  // Look B (#424): the next step, the other steps, then the papers at the right.
  // The parcel is on its way, so its box offers to correct the tracking number (#453).
  await expect(main.getByRole('button')).toHaveText([
    'Mark as delivered',
    'Record as come back',
    /^Download invoice/,
    'Correct the tracking number',
  ])

  await main.getByRole('button', { name: 'Record as come back' }).click()
  const recording = admin.getByRole('alertdialog', {
    name: `Did the parcel of order ${number} come back?`,
  })
  await expect(recording).toContainText(
    '₹9,999 goes back to the shopper, delivery included, to the account or card that paid it.',
  )
  await expect(recording).toContainText('The invoice is taken back by a credit note')
  const units = recording.getByLabel(/^Units back on sale/)
  await expect(units).toHaveValue('1')
  await units.fill('0')
  // Nothing goes without a note that says why the unit is written off.
  await recording.getByRole('button', { name: 'Record as come back' }).click()
  await expect(recording).toContainText('Please write why units are written off.')
  await recording.getByLabel('Note for the shop').fill('Its screen is cracked.')
  await look()
  await recording.getByRole('button', { name: 'Record as come back' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'come back' })).toHaveText(
    'The parcel is recorded as come back.',
  )
  await expect(recording).toBeHidden()
  await expect(standing).toContainText('Back with us')
  await expect(main.getByRole('region', { name: 'The parcel' })).toContainText(
    `Came back with ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(main.getByRole('region', { name: 'What came back' })).toContainText(
    'None back on sale, 1 written off',
  )
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText(
    'Its screen is cracked.',
  )

  // The stand-in sends the refund back at once, and the shop hears of it by itself: look again until then.
  await expect(async () => {
    await admin.goto(`/admin/orders/${number}`)
    await expect(main).toContainText('PaymentPaid online, and refunded', { timeout: 1_000 })
    await expect(main).toContainText(', taken back by ', { timeout: 1_000 })
  }).toPass({ timeout: 30_000 })
  const refunds = main.getByRole('region', { name: 'Refunds' }).getByRole('listitem')
  await expect(refunds).toHaveCount(1)
  await expect(refunds).toContainText(
    'Sent back to the shopper ₹9,999 of payment 1, because the courier brought the parcel back',
  )
  await expect(main.getByRole('button')).toHaveText([/^Download invoice/, /^Download credit note/])
  await look()

  // The account's, the payment's, the parcel's, the one of the parcel that came back, and the refund's.
  const emails = await emailsTo(email, 5)
  const cameBack = emails.find(({ Subject }) => Subject === `Your order ${number} came back to us`)
  expect(cameBack).toBeDefined()
  expect(cameBack!.Text).toContain(
    `The courier could not deliver your order ${number}, and brought it back to us.`,
  )
  expect(cameBack!.Text).toContain('We have started the refund of ₹9,999, the whole amount,')
  expect(cameBack!.Text).not.toContain('cracked')

  await shopper.goto(`/account/orders/${number}`)
  const shoppers = shopper.getByRole('main')
  await expect(shoppers).toContainText('Back with us')
  await expect(shopper.getByRole('region', { name: 'The parcel' })).toContainText(
    `Came back with ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(shoppers).toContainText('Paid online, and refunded.')
  await expect(shoppers).toContainText('Credit note number ')
  await expect(shoppers).not.toContainText('cracked')
  expect(await problemsOf(shopper)).toEqual([])
}

// B2: in cash, every unit back: nothing goes back, and the shopper has nothing to pay.
async function inCashAndAllBack(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const tracking = `AWB ${own}/2`
  const { email, number } = await ordered(shopper, sku)
  await ship(admin, number, courier, tracking)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')

  await main.getByRole('button', { name: 'Record as come back' }).click()
  const recording = admin.getByRole('alertdialog', {
    name: `Did the parcel of order ${number} come back?`,
  })
  await expect(recording).toContainText(
    'It was to be paid in cash on delivery, so nothing goes back.',
  )
  await recording.getByRole('button', { name: 'Record as come back' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'come back' })).toHaveText(
    'The parcel is recorded as come back.',
  )
  const payment = main.getByRole('definition').filter({ hasText: 'Cash on Delivery' })
  await expect(payment).toHaveText('Cash on Delivery, nothing to collect: the parcel came back.')
  await expect(main.getByRole('region', { name: 'What came back' })).toContainText('1 back on sale')
  await expect(main.getByRole('region', { name: 'Refunds' })).toHaveCount(0)
  await look()

  // The account's, the order's, the parcel's and the one of the parcel that came back, the newest first.
  const [cameBack] = await emailsTo(email, 4)
  expect(cameBack!.Subject).toBe(`Your order ${number} came back to us`)
  expect(cameBack!.Text).toContain(
    'It was to be paid in cash on delivery, so there is nothing to pay.',
  )
  expect(cameBack!.Text).not.toContain('refund')

  await shopper.goto(`/account/orders/${number}`)
  await expect(shopper.getByRole('main')).toContainText(
    'Cash on Delivery: nothing to pay, the parcel came back.',
  )
  await expect(shopper.getByRole('main')).not.toContainText('you pay')
  expect(await problemsOf(shopper)).toEqual([])
}

// B3: another tab recorded the parcel while this page still offered it.
async function recordedInAnotherTab(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { number } = await ordered(shopper, sku)
  await ship(admin, number, courier, `AWB ${own}/3`)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await expect(main.getByRole('button', { name: 'Record as come back' })).toBeVisible()
  await postOnce(admin, `/api/v1/admin/orders/${number}/return-to-origin`, {
    from: 'SHIPPED',
    unitsBack: [1],
  })

  await main.getByRole('button', { name: 'Record as come back' }).click()
  const recording = admin.getByRole('alertdialog', {
    name: `Did the parcel of order ${number} come back?`,
  })
  await recording.getByRole('button', { name: 'Record as come back' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody changed this order since you looked.',
  )
  await expect(recording).toBeHidden()
  // The page loaded the order again: back with the shop, and nothing more to press.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Back with us')
  await expect(main.getByRole('button', { name: 'Record as come back' })).toHaveCount(0)
  await look()
}
