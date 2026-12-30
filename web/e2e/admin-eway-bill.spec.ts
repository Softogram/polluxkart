import type { Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { aCourier, invoicesCanBeIssued, onSale, orderedOnline, type Courier } from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

// B2 asks for the refusal of a number that another parcel has, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** Six chargers of ₹9,999: a parcel above the limit of ₹50,000, whatever the delivery costs. */
const UNITS = 6

/** The rows B1 and B2 of docs/design/test/issue-431-e-way-bills.md. */
test('an admin ships a parcel above the limit only with its e-way bill, which the page shows and no other parcel can have', async ({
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
    // Five are in stock, and two orders take six each.
    expect(
      (await postOnce(page, `/api/v1/admin/inventory/stock/${sku}/receipts`, { quantity: 7 })).ok(),
    ).toBe(true)
    const courier = await aCourier(page, `Swift ${own}`)
    // The shop keeps its numbers for ever, so each run has one of its own: twelve digits of this moment.
    const ewayBill = String(Date.now()).slice(-12)
    const number = await shippedWithItsEwayBill(shopper, page, sku, courier, ewayBill, look)
    await theNumberStaysWithItsParcel(shopper, page, sku, courier, number, ewayBill, look)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

/** The number as the portal prints it, in groups of four, which the shop also shows. */
const readable = (ewayBill: string) => ewayBill.replace(/(\d{4})(?=\d)/g, '$1 ')

// B1: the dialog asks for the number, ships nothing without it, ships with it, and the page shows it under the parcel.
async function shippedWithItsEwayBill(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  ewayBill: string,
  look: () => Promise<void>,
) {
  const { number } = await orderedOnline(shopper, sku, UNITS)
  expect(
    (await postOnce(admin, `/api/v1/admin/orders/${number}/packing`, { from: 'CONFIRMED' })).ok(),
  ).toBe(true)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')

  await main.getByRole('button', { name: 'Ship this order' }).click()
  const shipping = admin.getByRole('alertdialog', { name: `Ship order ${number}?` })
  await expect(shipping).toContainText(
    /This parcel is worth ₹[\d,]+ with GST, so it needs an e-way bill\. Make it on the e-way bill portal first, then type its twelve digits\./,
  )
  await shipping.getByLabel('Courier').selectOption({ label: courier.name })
  await shipping.getByLabel('Tracking number').fill(`AWB ${number}`)
  await shipping.getByRole('button', { name: 'Ship the order' }).click()
  await expect(shipping).toContainText('Please type the e-way bill number.')
  await look()

  // As the portal prints it, with spaces, which the shop takes out.
  await shipping.getByLabel('E-way bill number').fill(readable(ewayBill))
  await shipping.getByRole('button', { name: 'Ship the order' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'shipped' })).toHaveText(
    'The order is shipped. The shopper gets an email with the tracking link.',
  )
  await expect(shipping).toBeHidden()
  await expect(main.getByRole('region', { name: 'The parcel' })).toContainText(
    `E-way bill ${readable(ewayBill)}`,
  )
  await look()

  // The shopper's page shows the parcel, and nothing of the e-way bill.
  await shopper.goto(`/account/orders/${number}`)
  const theirs = shopper.getByRole('region', { name: 'The parcel' })
  await expect(theirs).toContainText(`tracking number AWB ${number}.`)
  await expect(shopper.getByRole('main')).not.toContainText('E-way')
  expect(await problemsOf(shopper)).toEqual([])
  return number
}

// B2: the same parcel once more finishes nothing new, and another order cannot use the number.
async function theNumberStaysWithItsParcel(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  shipped: string,
  ewayBill: string,
  look: () => Promise<void>,
) {
  const again = await postOnce(admin, `/api/v1/admin/orders/${shipped}/shipment`, {
    from: 'PACKED',
    courierId: courier.id,
    trackingNumber: `AWB ${shipped}`,
    ewayBillNumber: ewayBill,
  })
  expect(again.ok()).toBe(true)
  const read = await admin.request.get(`/api/v1/admin/orders/${shipped}`)
  const { history } = (await read.json()) as { history: { to: string }[] }
  expect(history.filter(({ to }) => to === 'SHIPPED')).toHaveLength(1)

  const { number } = await orderedOnline(shopper, sku, UNITS)
  expect(
    (await postOnce(admin, `/api/v1/admin/orders/${number}/packing`, { from: 'CONFIRMED' })).ok(),
  ).toBe(true)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await main.getByRole('button', { name: 'Ship this order' }).click()
  const shipping = admin.getByRole('alertdialog', { name: `Ship order ${number}?` })
  await shipping.getByLabel('Courier').selectOption({ label: courier.name })
  await shipping.getByLabel('Tracking number').fill(`AWB ${number}`)
  await shipping.getByLabel('E-way bill number').fill(ewayBill)
  await shipping.getByRole('button', { name: 'Ship the order' }).click()

  await expect(shipping).toContainText(
    'Another parcel has this e-way bill number already. Please check the number on the portal.',
  )
  await expect(shipping.getByLabel('E-way bill number')).toHaveAttribute('aria-invalid', 'true')
  await look()
  await shipping.getByRole('button', { name: 'Go back' }).click()
  // Nothing was written: the order is still packed, and can still be shipped with another number.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Packed')
  await expect(main.getByRole('button', { name: 'Ship this order' })).toBeVisible()
  await expect(main).not.toContainText('Finish shipping')
}
