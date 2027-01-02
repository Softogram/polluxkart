import { readFile } from 'node:fs/promises'
import type { Locator, Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import { aCourier, invoicesCanBeIssued, onSale, ordered, type Courier } from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

// B2 asks for the refusal of a shipping that another tab made first, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 and B2 of docs/design/test/issue-149-pack-and-ship.md. */
test('an admin packs an order and ships it, the shopper is told where the parcel is, and a ship from another tab is told apart', async ({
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
    await packAndShip(shopper, page, sku, courier, own, look)
    await shippedInAnotherTab(shopper, page, sku, courier, look)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

// B1: packed, then shipped with the courier and a number; the page, the email and the shopper's page show the parcel.
async function packAndShip(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { email, number } = await ordered(shopper, sku)
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  await main.getByRole('button', { name: 'Mark as packed' }).click()
  const packing = admin.getByRole('alertdialog', { name: `Mark order ${number} as packed?` })
  await expect(packing).toContainText('the shopper can no longer cancel it')
  await look()
  await packing.getByRole('button', { name: 'Mark as packed' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'packed' })).toHaveText(
    'The order is packed.',
  )
  await expect(standing).toContainText('Packed')
  await expect(main.getByRole('button')).toHaveText(['Ship this order', 'Cancel this order'])
  await look()

  await main.getByRole('button', { name: 'Ship this order' }).click()
  const shipping = admin.getByRole('alertdialog', { name: `Ship order ${number}?` })
  // Nothing goes without the courier and the number.
  await shipping.getByRole('button', { name: 'Ship the order' }).click()
  await expect(shipping).toContainText('Please choose the courier.')
  await expect(shipping).toContainText('Please type the tracking number.')
  await shipping.getByLabel('Courier').selectOption({ label: courier.name })
  // A space and a slash, which the link must carry as %20 and %2F.
  const tracking = `AWB ${own}/1`
  await shipping.getByLabel('Tracking number').fill(tracking)
  await look()
  await shipping.getByRole('button', { name: 'Ship the order' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'shipped' })).toHaveText(
    'The order is shipped. The shopper gets an email with the tracking link.',
  )
  await expect(shipping).toBeHidden()
  await expect(standing).toContainText('Shipped')
  // Nothing more to press but the invoice that shipping issued (#156), which downloads, and the delivery (#150).
  const press = main.getByRole('button', { name: /^Download invoice / })
  // Look B (#424): the next step, the other steps, then the papers at the right.
  // The parcel is on its way, so its box offers to correct the tracking number (#453).
  await expect(main.getByRole('button')).toHaveText([
    'Mark as delivered',
    'Record as come back',
    /^Download invoice/,
    'Correct the tracking number',
  ])
  const invoice = (await press.getAttribute('aria-label'))!.replace('Download invoice ', '')
  expect(invoice).toMatch(/^[A-Z0-9]{1,3}\/\d\d-\d\d\/\d{6,}$/)
  expect(await downloaded(admin, press)).toBe(`invoice-${invoice.replaceAll('/', '-')}.pdf`)
  const link = `https://courier.example/track/${encodeURIComponent(tracking)}`
  const parcel = main.getByRole('region', { name: 'The parcel' })
  await expect(parcel).toContainText(
    `On its way with ${courier.name}, tracking number ${tracking}.`,
  )
  await expect(parcel.getByRole('link', { name: /Follow the parcel/ })).toHaveAttribute(
    'href',
    link,
  )
  await expect(main.getByRole('region', { name: 'What happened' })).toContainText('Shipped by')
  await look()

  // The account's, the order's and the parcel's, the newest first.
  const [shipped] = await emailsTo(email, 3)
  expect(shipped!.Subject).toBe(`Your order ${number} is on its way`)
  expect(shipped!.Text).toContain(
    `has left us with ${courier.name}. Its tracking number is ${tracking}.`,
  )
  expect(shipped!.Text).toContain(link)
  expect(shipped!.Text).toContain('Please keep ₹9,999 ready for the courier, in cash.')
  expect(shipped!.Text).toContain(`Your GST invoice is ${invoice}.`)
  expect(shipped!.Text).toContain(`/account/orders/${number}`)
  expect(shipped!.HTML).toContain(`href="${link}"`)

  await shopper.goto(`/account/orders/${number}`)
  const theirs = shopper.getByRole('region', { name: 'The parcel' })
  await expect(theirs).toContainText(
    `On its way with ${courier.name}, tracking number ${tracking}.`,
  )
  const follow = theirs.getByRole('link', { name: /Follow your parcel/ })
  await expect(follow).toHaveAttribute('href', link)
  await expect(follow).toHaveAttribute('target', '_blank')
  // The invoice that the email named, as the shopper's own (#156).
  const theirInvoice = shopper.getByRole('button', { name: `Download invoice ${invoice}` })
  expect(await downloaded(shopper, theirInvoice)).toBe(
    `invoice-${invoice.replaceAll('/', '-')}.pdf`,
  )
  await expect(shopper.getByText('The invoice is downloading.')).toBeVisible()
  expect(await problemsOf(shopper)).toEqual([])
}

/** Presses the button, checks that the file it downloads is a PDF, and answers with the file's name. */
async function downloaded(page: Page, press: Locator) {
  const download = page.waitForEvent('download')
  await press.click()
  const file = await download
  expect((await readFile(await file.path())).subarray(0, 5).toString('latin1')).toBe('%PDF-')
  return file.suggestedFilename()
}

// B2: another tab shipped the order with another parcel while this page still showed it packed.
async function shippedInAnotherTab(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  look: () => Promise<void>,
) {
  const { number } = await ordered(shopper, sku)
  await postOnce(admin, `/api/v1/admin/orders/${number}/packing`, { from: 'CONFIRMED' })
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await expect(main.getByRole('button', { name: 'Ship this order' })).toBeVisible()
  await postOnce(admin, `/api/v1/admin/orders/${number}/shipment`, {
    from: 'PACKED',
    courierId: courier.id,
    trackingNumber: 'FIRST-1',
  })

  await main.getByRole('button', { name: 'Ship this order' }).click()
  const shipping = admin.getByRole('alertdialog', { name: `Ship order ${number}?` })
  await shipping.getByLabel('Courier').selectOption({ label: courier.name })
  await shipping.getByLabel('Tracking number').fill('SECOND-2')
  await shipping.getByRole('button', { name: 'Ship the order' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody changed this order since you looked.',
  )
  await expect(shipping).toBeHidden()
  // The page loaded the order again: shipped by the other tab, with its parcel, and only its delivery to mark.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Shipped')
  await expect(main.getByRole('region', { name: 'The parcel' })).toContainText(
    'tracking number FIRST-1.',
  )
  await expect(main).not.toContainText('SECOND-2')
  await expect(main.getByRole('button')).toHaveText([
    'Mark as delivered',
    'Record as come back',
    'Download invoice',
    'Correct the tracking number',
  ])
  await look()
}
