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

// B3 asks for the refusal of an acceptance after another tab declined the return, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/**
 * The rows B1, B2 and B3 of docs/design/test/issue-401-accept-returns.md, and B1 of
 * docs/design/test/issue-402-cash-paid-back.md, which pays back the cash that B2 owes.
 */
test('an admin accepts a return, the money goes back once, the shopper is told, and a decline from another tab is told apart', async ({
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
    await declinedInAnotherTab(shopper, page, sku, courier, own, look)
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

// B1: paid online, its one unit written off with a note; one refund, a credit note, and the shopper is told.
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
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  // Look B (#424): the next step, the other steps, then the papers at the right.
  await expect(main.getByRole('button')).toHaveText([
    'Accept the return',
    // #403: the same item again, in place of a refund.
    'Send a replacement',
    'Decline the return',
    /^Download invoice/,
  ])

  await main.getByRole('button', { name: 'Accept the return' }).click()
  const accepting = admin.getByRole('alertdialog', {
    name: `Accept the return of order ${number}?`,
  })
  await expect(accepting).toContainText('Why the shopper asked: It arrived damaged.')
  await expect(accepting).toContainText(
    '₹9,999 goes back to the shopper, delivery included, to the account or card that paid it.',
  )
  await expect(accepting).toContainText('The invoice is taken back by a credit note')
  const units = accepting.getByLabel(/^Units back on sale/)
  // Empty, so that the admin types what they found.
  await expect(units).toHaveValue('')
  await accepting.getByRole('button', { name: 'Accept the return' }).click()
  await expect(accepting).toContainText('Give a number from 0 to 1.')
  await units.fill('0')
  // Nothing goes without a note that says why the unit is written off.
  await accepting.getByRole('button', { name: 'Accept the return' }).click()
  await expect(accepting).toContainText('Please write why units are written off.')
  await accepting.getByLabel('Note for the shop').fill('Its screen is cracked.')
  await look()
  await accepting.getByRole('button', { name: 'Accept the return' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'accepted' })).toHaveText(
    'The return is accepted.',
  )
  await expect(accepting).toBeHidden()
  await expect(standing).toContainText('Returned')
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
    'Sent back to the shopper ₹9,999 of payment 1, because the shopper returned it',
  )
  await expect(main.getByRole('button')).toHaveText([/^Download invoice/, /^Download credit note/])
  await look()

  // The account's, the payment's, the parcel's, the delivery's, the request's, the acceptance's and the refund's.
  const emails = await emailsTo(email, 7)
  const accepted = emails.find(
    ({ Subject }) => Subject === `We have accepted the return of order ${number}`,
  )
  expect(accepted).toBeDefined()
  expect(accepted!.Text).toContain(
    `Your order ${number} is back with us, and we have accepted its return.`,
  )
  expect(accepted!.Text).toContain('We have started the refund of ₹9,999, the whole amount,')
  expect(accepted!.Text).not.toContain('cracked')

  await shopper.goto(`/account/orders/${number}`)
  const shoppers = shopper.getByRole('main')
  await expect(shoppers).toContainText('Returned')
  await expect(shoppers).toContainText('We have it back.')
  await expect(shoppers).toContainText('Paid online, and refunded.')
  await expect(shoppers).toContainText('Credit note number ')
  await expect(shoppers).not.toContainText('cracked')
  expect(await problemsOf(shopper)).toEqual([])
}

// B2: in cash, first without its cash recorded, then after "Record the cash": the shop owes the cash back.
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
  await expect(main.getByRole('button')).toHaveText([
    'Record the cash',
    'Decline the return',
    /^Download invoice/,
  ])
  await expect(main).toContainText(
    'A return of an order paid in cash is accepted once its cash is recorded.',
  )
  await look()

  await main.getByRole('button', { name: 'Record the cash' }).click()
  const recording = admin.getByRole('alertdialog', { name: `Record the cash of order ${number}?` })
  await recording.getByRole('button', { name: 'Record the cash' }).click()
  await expect(recording).toBeHidden()
  // Look B (#424): the next step, the other steps, then the papers at the right.
  await expect(main.getByRole('button')).toHaveText([
    'Accept the return',
    // #403: the same item again, in place of a refund.
    'Send a replacement',
    'Decline the return',
    /^Download invoice/,
  ])
  await expect(main).not.toContainText('accepted once its cash is recorded')

  await main.getByRole('button', { name: 'Accept the return' }).click()
  const accepting = admin.getByRole('alertdialog', {
    name: `Accept the return of order ${number}?`,
  })
  await expect(accepting).toContainText(
    "₹9,999 was paid in cash. The shop owes it back, and pays it to the shopper's UPI ID or bank account.",
  )
  await accepting.getByLabel(/^Units back on sale/).fill('1')
  await accepting.getByRole('button', { name: 'Accept the return' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'accepted' })).toHaveText(
    'The return is accepted.',
  )
  await expect(main.getByRole('definition').filter({ hasText: 'Paid in cash' })).toContainText(
    'Paid in cash, owed back to the shopper',
  )
  await expect(main.getByRole('region', { name: 'What came back' })).toContainText('1 back on sale')
  await expect(main.getByRole('region', { name: 'Refunds' })).toHaveCount(0)
  await expect(async () => {
    await admin.goto(`/admin/orders/${number}`)
    await expect(main).toContainText(', taken back by ', { timeout: 1_000 })
  }).toPass({ timeout: 30_000 })
  await look()

  // The account's, the order's, the parcel's, the delivery's, the request's and the acceptance's, the newest first.
  const [accepted] = await emailsTo(email, 6)
  expect(accepted!.Subject).toBe(`We have accepted the return of order ${number}`)
  expect(accepted!.Text).toContain(
    'You paid ₹9,999 in cash on delivery. We pay it back to a UPI ID or bank account of yours within 7 working days',
  )
  expect(accepted!.Text).not.toContain('account or card')

  await shopper.goto(`/account/orders/${number}`)
  await expect(shopper.getByRole('main')).toContainText(
    'Paid in cash. We pay it back to you, and get in touch to ask where to send it.',
  )
  expect(await problemsOf(shopper)).toEqual([])

  await paidBackByUpi(shopper, admin, number, email, look)
}

// B1 of #402: the cash that the shop owes is sent by UPI, recorded once, and the shopper is told.
async function paidBackByUpi(
  shopper: Page,
  admin: Page,
  number: string,
  email: string,
  look: () => Promise<void>,
) {
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await main.getByRole('button', { name: 'Record the cash paid back' }).click()
  const paying = admin.getByRole('alertdialog', {
    name: `Record the cash paid back for order ${number}?`,
  })
  await expect(paying).toContainText("Send ₹9,999 from the shop's bank first")
  // Empty, so that the admin types what the bank's receipt says.
  await expect(paying.getByLabel('Amount sent, in rupees')).toHaveValue('')
  await paying.getByLabel('Amount sent, in rupees').fill('9999')
  await paying.getByLabel('How it was sent').selectOption('UPI')
  await paying.getByLabel('UPI ID').fill('shopper.402@okaxis')
  await paying.getByLabel("The bank's reference").fill('412345678901')
  await look()
  await paying.getByRole('button', { name: 'Record the cash paid back' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'paid back' })).toHaveText(
    'The cash paid back is recorded.',
  )
  await expect(paying).toBeHidden()
  await expect(main.getByRole('definition').filter({ hasText: 'Paid in cash' })).toContainText(
    'Paid in cash, and paid back to the shopper',
  )
  await expect(main).toContainText(
    'Paid back ₹9,999 by UPI to shopper.402@okaxis, reference 412345678901.',
  )
  await expect(main.getByRole('button', { name: 'Record the cash paid back' })).toHaveCount(0)
  await look()

  // The six of B2, and the payback's, the newest first.
  const [paid] = await emailsTo(email, 7)
  expect(paid!.Subject).toBe(`We have paid back the cash of order ${number}`)
  expect(paid!.Text).toContain(
    `We have paid back ₹9,999, the cash that you paid on delivery for order ${number}, by UPI.`,
  )
  expect(paid!.Text).toContain("The bank's reference of the payment is 412345678901.")
  expect(paid!.Text).not.toContain('okaxis')

  await shopper.goto(`/account/orders/${number}`)
  await expect(shopper.getByRole('main')).toContainText('Paid in cash, and refunded.')
  await expect(shopper.getByRole('main')).not.toContainText('okaxis')
  expect(await problemsOf(shopper)).toEqual([])
}

// B3: another tab declined the return while this page still offered to accept it.
async function declinedInAnotherTab(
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
  await expect(main.getByRole('button', { name: 'Accept the return' })).toBeVisible()
  await postOnce(admin, `/api/v1/admin/orders/${number}/return-decline`, {
    from: 'RETURN_REQUESTED',
    note: 'Declined in the other tab.',
  })

  await main.getByRole('button', { name: 'Accept the return' }).click()
  const accepting = admin.getByRole('alertdialog', {
    name: `Accept the return of order ${number}?`,
  })
  await accepting.getByLabel(/^Units back on sale/).fill('1')
  await accepting.getByRole('button', { name: 'Accept the return' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody changed this order since you looked.',
  )
  await expect(accepting).toBeHidden()
  // The page loaded the order again: delivered, as the other tab left it, and nothing came back.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Delivered')
  await expect(main.getByRole('button', { name: 'Accept the return' })).toHaveCount(0)
  await expect(main.getByRole('region', { name: 'What came back' })).toHaveCount(0)
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText(
    'Declined in the other tab.',
  )
  await look()
}
