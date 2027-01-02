import { readFile } from 'node:fs/promises'
import type { Locator, Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import {
  aCourier,
  dayInWords,
  invoicesCanBeIssued,
  onSale,
  orderedOnline,
  todayInIndia,
  type Courier,
} from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 and B2 of docs/design/test/issue-435-ship-replacement.md. */
test('an admin ships a replacement with its delivery challan and marks it delivered, its stock leaves once, and the shopper is told', async ({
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
    await shipAndDeliver(shopper, page, sku, courier, own, look)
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

/** The return accepted with a replacement, its one unit back on sale. */
async function replacementDue(admin: Page, number: string) {
  const accepted = await postOnce(admin, `/api/v1/admin/orders/${number}/return-replacement`, {
    from: 'RETURN_REQUESTED',
    unitsBack: [1],
    note: null,
  })
  expect(accepted.status()).toBe(200)
}

/** On hand and held for orders, of the charger. */
async function stockOf(admin: Page, sku: string): Promise<{ onHand: number; reserved: number }> {
  const read = await admin.request.get(`/api/v1/admin/inventory/stock?sku=${sku}`)
  expect(read.status()).toBe(200)
  const [stock] = ((await read.json()) as { items: { onHand: number; reserved: number }[] }).items
  return { onHand: stock!.onHand, reserved: stock!.reserved }
}

/** Presses the button, checks that the file it downloads is a PDF, and answers with the file's name. */
async function downloaded(page: Page, press: Locator) {
  const download = page.waitForEvent('download')
  await press.click()
  const file = await download
  expect((await readFile(await file.path())).subarray(0, 5).toString('latin1')).toBe('%PDF-')
  return file.suggestedFilename()
}

// B1: shipped with a courier and a number, which issues the challan and sells the held unit; then delivered.
// B2: the same press again, as after an answer that never came, changes nothing.
async function shipAndDeliver(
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
  await replacementDue(admin, number)
  // The unit that came back goes back on sale by itself a moment later, and one more is held for the replacement.
  await expect
    .poll(() => stockOf(admin, sku), { timeout: 20_000 })
    .toEqual({ onHand: before.onHand + 1, reserved: before.reserved + 1 })
  const held = await stockOf(admin, sku)

  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  // Look B (#424): the next step first, then the papers at the right.
  await expect(main.getByRole('button')).toHaveText(['Ship the replacement', /^Download invoice/])
  await main.getByRole('button', { name: 'Ship the replacement' }).click()
  const shipping = admin.getByRole('alertdialog', {
    name: `Ship the replacement of order ${number}?`,
  })
  await expect(shipping).toContainText('Its delivery challan is issued now')
  await expect(shipping).toContainText('The replacement costs the shopper nothing.')
  await expect(shipping).not.toContainText('₹')
  // Nothing goes without the courier and the number.
  await shipping.getByRole('button', { name: 'Ship the replacement' }).click()
  await expect(shipping).toContainText('Please choose the courier.')
  await shipping.getByLabel('Courier').selectOption({ label: courier.name })
  const tracking = `AWB ${own}/2`
  await shipping.getByLabel('Tracking number').fill(tracking)
  await look()
  await shipping.getByRole('button', { name: 'Ship the replacement' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'shipped' })).toHaveText(
    'The replacement is shipped. The shopper gets an email with the tracking link.',
  )
  await expect(shipping).toBeHidden()
  await expect(standing).toContainText('Replacement shipped')
  // The replacement is on its way, so its box offers to correct its tracking number (#453).
  await expect(main.getByRole('button')).toHaveText([
    'Mark the replacement as delivered',
    /^Download invoice/,
    /^Download delivery challan/,
    'Correct the tracking number',
  ])
  const press = main.getByRole('button', { name: /^Download delivery challan / })
  const challan = (await press.getAttribute('aria-label'))!.replace(
    'Download delivery challan ',
    '',
  )
  expect(challan).toMatch(/^DC\/\d\d-\d\d\/\d{6,}$/)
  expect(await downloaded(admin, press)).toBe(
    `delivery-challan-${challan.replaceAll('/', '-')}.pdf`,
  )
  const link = `https://courier.example/track/${encodeURIComponent(tracking)}`
  const parcel = main.getByRole('region', { name: 'The replacement' })
  await expect(parcel).toContainText(
    `On its way with ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(parcel.getByRole('link', { name: /Follow the replacement/ })).toHaveAttribute(
    'href',
    link,
  )
  await expect(main.getByRole('region', { name: 'The parcel' })).toContainText(
    `Delivered by ${courier.name}, tracking number AWB ${own}/1.`,
  )
  // The held unit left the shop: one fewer on hand, and none held any more.
  expect(await stockOf(admin, sku)).toEqual({
    onHand: held.onHand - 1,
    reserved: held.reserved - 1,
  })
  // Nothing was charged or given back.
  await expect(main).toContainText('PaymentPaid online')
  await expect(main).not.toContainText(', taken back by ')
  await look()

  // B2: the same parcel once more, with a key of its own, is the same shipping: one challan, one unit.
  const again = await postOnce(admin, `/api/v1/admin/orders/${number}/replacement-shipment`, {
    from: 'REPLACEMENT_DUE',
    courierId: courier.id,
    trackingNumber: tracking,
  })
  expect(again.status()).toBe(200)
  expect(((await again.json()) as { challanNumber: string }).challanNumber).toBe(challan)
  expect(await stockOf(admin, sku)).toEqual({
    onHand: held.onHand - 1,
    reserved: held.reserved - 1,
  })

  // The account's, the payment's, the parcel's, the delivery's, the request's, the replacement's and its parcel's.
  const [shipped] = await emailsTo(email, 7)
  expect(shipped!.Subject).toBe(`Your replacement for order ${number} is on its way`)
  expect(shipped!.Text).toContain(
    `has left us with ${courier.name}. Its tracking number is ${tracking}.`,
  )
  expect(shipped!.Text).toContain('It comes at no charge, so there is nothing to pay.')
  expect(shipped!.Text).toContain(`It travels with delivery challan ${challan}`)
  expect(shipped!.Text).toContain(link)

  await main.getByRole('button', { name: 'Mark the replacement as delivered' }).click()
  const delivering = admin.getByRole('alertdialog', {
    name: `Mark the replacement of order ${number} as delivered?`,
  })
  await expect(delivering).not.toContainText('cash')
  // B2 of docs/design/test/issue-455-day-of-delivery.md: the day of the replacement's delivery, today first.
  const day = delivering.getByLabel('Delivered on')
  const today = await day.inputValue()
  expect(today).toMatch(/^\d{4}-\d{2}-\d{2}$/)
  await expect(day).toHaveAttribute('max', today)
  await delivering.getByRole('button', { name: 'Mark the replacement as delivered' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'delivered' })).toHaveText(
    'The replacement is delivered.',
  )
  await expect(standing).toContainText('Replaced')
  await expect(main.getByRole('button')).toHaveText([
    /^Download invoice/,
    /^Download delivery challan/,
  ])
  await expect(parcel).toContainText(`Delivered by ${courier.name}, tracking number ${tracking}.`)
  // Five bars with their ticks: each word fits under its own bar, also on the narrowest phone (#424).
  const bars = main.getByRole('region', { name: 'Where the order stands' })
  await expect(bars.getByRole('listitem')).toHaveCount(5)
  for (const box of [bars.getByRole('list'), ...(await bars.getByRole('listitem').all())])
    expect(await box.evaluate((part) => part.scrollWidth - part.clientWidth)).toBe(0)
  await look()

  const [replaced] = await emailsTo(email, 8)
  expect(replaced!.Subject).toBe(`The replacement for order ${number} was delivered`)
  expect(replaced!.Text).toContain(`was delivered on ${dayInWords(today)}.`)

  await shopper.goto(`/account/orders/${number}`)
  const shoppers = shopper.getByRole('main')
  await expect(shoppers).toContainText('Your replacement was delivered.')
  await expect(shoppers.getByRole('region', { name: 'The replacement' })).toContainText(
    `Delivered by ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(shoppers).toContainText(`Delivery challan number ${challan}.`)
  await expect(shoppers).not.toContainText('Credit note number ')
  // The challan as the shopper's own, by their order.
  const theirs = shopper.getByRole('button', { name: `Download delivery challan ${challan}` })
  expect(await downloaded(shopper, theirs)).toBe(
    `delivery-challan-${challan.replaceAll('/', '-')}.pdf`,
  )
  await expect(shopper.getByText('The delivery challan is downloading.')).toBeVisible()
  expect(await problemsOf(shopper)).toEqual([])
}
