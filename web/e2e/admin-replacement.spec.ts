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
  todayInIndia,
  type Courier,
} from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

// B3 and B4 ask for refusals, a replacement after another tab accepted the return and one with too few in stock,
// and the browser notes their 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 to B4 of docs/design/test/issue-403-replacement.md. */
test('an admin sends a replacement in place of a refund: stock is held once, nothing goes back, and the shopper is told', async ({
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
    await inCashAfterItsCash(shopper, page, sku, courier, own, look)
    await acceptedInAnotherTab(shopper, page, sku, courier, own, look)
    await tooFewInStock(shopper, page, sku, courier, own, look)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

/** Packed, shipped and delivered by the admin's addresses, and a return asked for because it arrived damaged. */
async function asked(admin: Page, number: string, courier: Courier, tracking: string) {
  const orders = `/api/v1/admin/orders/${number}`
  await postOnce(admin, `${orders}/packing`, { from: 'CONFIRMED' })
  await postOnce(admin, `${orders}/shipment`, {
    from: 'PACKED',
    courierId: courier.id,
    trackingNumber: tracking,
  })
  await postOnce(admin, `${orders}/delivery`, {
    from: 'SHIPPED',
    deliveredOn: todayInIndia(),
  })
  await postOnce(admin, `${orders}/return-request`, { from: 'DELIVERED', reason: 'DAMAGED' })
}

/** On hand and held for orders, of the charger. */
async function stockOf(admin: Page, sku: string): Promise<{ onHand: number; reserved: number }> {
  const read = await admin.request.get(`/api/v1/admin/inventory/stock?sku=${sku}`)
  expect(read.status()).toBe(200)
  const [stock] = ((await read.json()) as { items: { onHand: number; reserved: number }[] }).items
  return { onHand: stock!.onHand, reserved: stock!.reserved }
}

// B1: paid online, its one unit written off with a note; one more held in stock, no refund, no credit note.
async function paidOnlineAndWrittenOff(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { email, number } = await orderedOnline(shopper, sku)
  await asked(admin, number, courier, `AWB ${own}/1`)
  const before = await stockOf(admin, sku)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  // Look B (#424): the next step, the other steps, then the papers at the right.
  await expect(main.getByRole('button')).toHaveText([
    'Accept the return',
    'Send a replacement',
    'Decline the return',
    /^Download invoice/,
  ])

  await main.getByRole('button', { name: 'Send a replacement' }).click()
  const replacing = admin.getByRole('alertdialog', {
    name: `Send a replacement for order ${number}?`,
  })
  await expect(replacing).toContainText('Why the shopper asked: It arrived damaged.')
  await expect(replacing).toContainText(
    'The shopper chose a replacement of the same item, at no charge.',
  )
  await expect(replacing).toContainText('nothing goes back, and no credit note is issued')
  await expect(replacing).not.toContainText('₹')
  const units = replacing.getByLabel(/^Units back on sale/)
  // Empty, so that the admin types what they found.
  await expect(units).toHaveValue('')
  await units.fill('0')
  // Nothing goes without a note that says why the unit is written off.
  await replacing.getByRole('button', { name: 'Send a replacement' }).click()
  await expect(replacing).toContainText('Please write why units are written off.')
  await replacing.getByLabel('Note for the shop').fill('Its screen is cracked.')
  await look()
  await replacing.getByRole('button', { name: 'Send a replacement' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'replacement' })).toHaveText(
    'The return is accepted with a replacement.',
  )
  await expect(replacing).toBeHidden()
  await expect(standing).toContainText('Replacement coming')
  await expect(main.getByRole('region', { name: 'What came back' })).toContainText(
    'None back on sale, 1 written off',
  )
  await expect(main.getByRole('region', { name: 'The return' })).toContainText(
    'Accepted with a replacement of the same item at no charge.',
  )
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText(
    'Its screen is cracked.',
  )
  // The written-off unit never goes back on sale, and one more is held for the replacement.
  expect(await stockOf(admin, sku)).toEqual({
    onHand: before.onHand,
    reserved: before.reserved + 1,
  })

  // The shop sends nothing back by itself: no refund and no credit note, also a while later.
  await admin.goto(`/admin/orders/${number}`)
  await expect(main).toContainText('PaymentPaid online')
  await expect(main).not.toContainText('the refund has started')
  await expect(main).not.toContainText('and refunded')
  await expect(main).not.toContainText(', taken back by ')
  await expect(main.getByRole('region', { name: 'Refunds' })).toHaveCount(0)
  // What is left to do is to ship the replacement (#435).
  await expect(main.getByRole('button')).toHaveText(['Ship the replacement', /^Download invoice/])
  await look()

  // The account's, the payment's, the parcel's, the delivery's, the request's and the replacement's.
  const emails = await emailsTo(email, 6)
  const replaced = emails.find(
    ({ Subject }) => Subject === `We are sending a replacement for order ${number}`,
  )
  expect(replaced).toBeDefined()
  expect(replaced!.Text).toContain(
    'As you chose, we are sending you the same item again, at no charge.',
  )
  expect(replaced!.Text).not.toContain('cracked')
  expect(emails.map(({ Subject }) => Subject)).not.toContain(
    `We have accepted the return of order ${number}`,
  )

  await shopper.goto(`/account/orders/${number}`)
  const shoppers = shopper.getByRole('main')
  await expect(shoppers).toContainText('Replacement coming')
  await expect(shoppers).toContainText(
    'We have your return, and we are sending you the same item again.',
  )
  await expect(shoppers).toContainText('Paid online.')
  await expect(shoppers).not.toContainText('Credit note number ')
  await expect(shoppers).not.toContainText('cracked')
  expect(await problemsOf(shopper)).toEqual([])
}

// B2: in cash, only once its cash is recorded; the unit back on sale goes back, and the cash stays the shop's.
async function inCashAfterItsCash(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { email, number } = await ordered(shopper, sku)
  await asked(admin, number, courier, `AWB ${own}/2`)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  // Neither acceptance before the cash is recorded.
  await expect(main.getByRole('button')).toHaveText([
    'Record the cash',
    'Decline the return',
    /^Download invoice/,
  ])

  await main.getByRole('button', { name: 'Record the cash' }).click()
  const recording = admin.getByRole('alertdialog', { name: `Record the cash of order ${number}?` })
  await recording.getByRole('button', { name: 'Record the cash' }).click()
  await expect(recording).toBeHidden()
  // Look B (#424): the next step, the other steps, then the papers at the right.
  await expect(main.getByRole('button')).toHaveText([
    'Accept the return',
    'Send a replacement',
    'Decline the return',
    /^Download invoice/,
  ])
  const before = await stockOf(admin, sku)

  await main.getByRole('button', { name: 'Send a replacement' }).click()
  const replacing = admin.getByRole('alertdialog', {
    name: `Send a replacement for order ${number}?`,
  })
  await expect(replacing).not.toContainText('owes it back')
  await replacing.getByLabel(/^Units back on sale/).fill('1')
  await replacing.getByRole('button', { name: 'Send a replacement' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'replacement' })).toHaveText(
    'The return is accepted with a replacement.',
  )
  await expect(main.getByRole('region', { name: 'What came back' })).toContainText('1 back on sale')
  await expect(main).not.toContainText('owed back')
  await expect(main.getByRole('button', { name: 'Record the cash paid back' })).toHaveCount(0)
  // The unit back on sale goes back by itself a moment later, and one more is held for the replacement.
  await expect
    .poll(() => stockOf(admin, sku), { timeout: 20_000 })
    .toEqual({ onHand: before.onHand + 1, reserved: before.reserved + 1 })
  await look()

  // The account's, the order's, the parcel's, the delivery's, the request's and the replacement's, the newest first.
  const [replaced] = await emailsTo(email, 6)
  expect(replaced!.Subject).toBe(`We are sending a replacement for order ${number}`)
  expect(replaced!.Text).toContain('You keep what you paid, and nothing is refunded.')

  await shopper.goto(`/account/orders/${number}`)
  const shoppers = shopper.getByRole('main')
  await expect(shoppers).toContainText('Replacement coming')
  await expect(shoppers).toContainText('Paid in cash on delivery.')
  await expect(shoppers).not.toContainText('We pay it back to you')
  expect(await problemsOf(shopper)).toEqual([])
}

// B3: another tab accepted the return with a refund while this page still offered a replacement.
async function acceptedInAnotherTab(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { number } = await orderedOnline(shopper, sku)
  await asked(admin, number, courier, `AWB ${own}/3`)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await expect(main.getByRole('button', { name: 'Send a replacement' })).toBeVisible()
  const was = await stockOf(admin, sku)
  await postOnce(admin, `/api/v1/admin/orders/${number}/return-accept`, {
    from: 'RETURN_REQUESTED',
    unitsBack: [1],
    note: null,
  })
  // The unit of the other tab's acceptance goes back on sale by itself.
  await expect
    .poll(async () => (await stockOf(admin, sku)).onHand, { timeout: 20_000 })
    .toBe(was.onHand + 1)
  const before = await stockOf(admin, sku)

  await main.getByRole('button', { name: 'Send a replacement' }).click()
  const replacing = admin.getByRole('alertdialog', {
    name: `Send a replacement for order ${number}?`,
  })
  await replacing.getByLabel(/^Units back on sale/).fill('1')
  await replacing.getByRole('button', { name: 'Send a replacement' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody changed this order since you looked.',
  )
  await expect(replacing).toBeHidden()
  // The page loaded the order again: returned, as the other tab left it, with nothing held for a replacement.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Returned')
  await expect(main.getByRole('button', { name: 'Send a replacement' })).toHaveCount(0)
  expect(await stockOf(admin, sku)).toEqual(before)
  await look()
}

// B4: too few in stock for a replacement; nothing changes, and the refund is still there to choose.
async function tooFewInStock(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { number } = await orderedOnline(shopper, sku)
  await asked(admin, number, courier, `AWB ${own}/4`)
  const { onHand, reserved } = await stockOf(admin, sku)
  // Every free unit lost, so that the replacements of B1 and B2 hold the last ones.
  const lost = await postOnce(admin, `/api/v1/admin/inventory/stock/${sku}/adjustments`, {
    change: reserved - onHand,
    cause: 'LOST',
  })
  expect(lost.status()).toBe(201)
  const before = await stockOf(admin, sku)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')

  await main.getByRole('button', { name: 'Send a replacement' }).click()
  const replacing = admin.getByRole('alertdialog', {
    name: `Send a replacement for order ${number}?`,
  })
  await replacing.getByLabel(/^Units back on sale/).fill('1')
  await replacing.getByRole('button', { name: 'Send a replacement' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'The shop has too few in stock to send a replacement now. The shopper can have a refund instead.',
  )
  await expect(replacing).toBeHidden()
  expect(await stockOf(admin, sku)).toEqual(before)
  await look()

  // The order still waits for its return, and the refund is there to choose.
  await admin.goto(`/admin/orders/${number}`)
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText(
    'Return requested',
  )
  await main.getByRole('button', { name: 'Accept the return' }).click()
  const accepting = admin.getByRole('alertdialog', {
    name: `Accept the return of order ${number}?`,
  })
  await accepting.getByLabel(/^Units back on sale/).fill('1')
  await accepting.getByRole('button', { name: 'Accept the return' }).click()
  await expect(main.getByRole('status').filter({ hasText: 'accepted' })).toHaveText(
    'The return is accepted.',
  )
}
