import { readFile } from 'node:fs/promises'
import type { Locator, Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import { painted } from './painter'
import { ownLetters, sell } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { becomeShopper, post, postOnce, put } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const PLACED = new RegExp(`/orders/${NUMBER.source}/confirmation$`)
const SETTINGS = '/api/v1/admin/invoices/settings'
const TRACKING_PAGE = 'https://courier.example/track/{number}'

/** Everything that an invoice prints of the shop is made up, as in e2e/tax-settings.spec.ts, which types in the same. */
const DETAILS = {
  legalName: 'Sample Traders',
  gstin: '09AAAAA0000A1Z0',
  state: 'UTTAR_PRADESH',
  addressLine1: '1 Example Road',
  addressLine2: '',
  city: 'Sample Town',
  pincode: '226001',
  invoicePrefix: 'PK',
}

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

/**
 * The shop issues an invoice only with all its details and a signature. It keeps them for ever once they are there,
 * so they are typed in only when they are missing, and the signature that the browser paints is a JPEG of its own.
 */
async function invoicesCanBeIssued(admin: Page) {
  const read = async () =>
    (await (await admin.request.get(SETTINGS)).json()) as {
      version: number
      complete: boolean
      legalName: string | null
      signature: { sha256: string | null; version: number }
    }
  const now = await read()
  if (now.complete) return
  if (now.legalName === null) await put(admin, `${SETTINGS}?version=${now.version}`, DETAILS)
  if (now.signature.sha256 === null) {
    await admin.request.get('/api/v1/csrf')
    const token = (await admin.context().cookies()).find(
      ({ name }) => name === '__Host-XSRF-TOKEN',
    )!.value
    const changed = await admin.request.put(
      `${SETTINGS}/signature?version=${now.signature.version}`,
      {
        data: await painted(admin, 'image/jpeg', 600, 200),
        headers: { 'X-XSRF-TOKEN': token, 'Content-Type': 'image/jpeg' },
      },
    )
    expect(changed.status()).toBe(204)
  }
  expect((await read()).complete).toBe(true)
}

/** A charger of ₹9,999 with five in stock, delivered everywhere in 2 to 4 days, also in cash. */
async function onSale(admin: Page, own: string): Promise<string> {
  await onlyEverywhereElse(admin, {
    rule: 'IN_DAYS',
    fewestDays: 2,
    mostDays: 4,
    cashOnDelivery: true,
  })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `AC-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const read = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await read.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
  return sku!.id
}

/** A courier with a tracking page. The shop keeps its couriers for ever, so each run adds one of its own. */
async function aCourier(admin: Page, name: string) {
  const added = await post(admin, '/api/v1/admin/shipping/couriers', {
    name,
    trackingPage: TRACKING_PAGE,
  })
  const { id } = (await added.json()) as { id: string }
  return { id, name }
}

/** A new shopper orders the charger in cash. */
async function ordered(shopper: Page, sku: string) {
  await shopper.context().clearCookies()
  const email = await becomeShopper(shopper)
  await post(shopper, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(shopper, '/api/v1/cart/items', { sku, quantity: 1 })
  await shopper.goto('/checkout')
  const main = shopper.getByRole('main')
  await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
  await main
    .getByRole('region', { name: 'What it costs' })
    .getByRole('button', { name: 'Place order' })
    .click()
  await expect(shopper).toHaveURL(PLACED)
  return { email, number: NUMBER.exec(shopper.url())![0] }
}

// B1: packed, then shipped with the courier and a number; the page, the email and the shopper's page show the parcel.
async function packAndShip(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: { id: string; name: string },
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
  // Nothing more to press but the invoice that shipping issued (#156), which downloads.
  const press = main.getByRole('button', { name: /^Download invoice / })
  await expect(main.getByRole('button')).toHaveCount(1)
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
  courier: { id: string; name: string },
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
  // The page loaded the order again: shipped by the other tab, with its parcel, and nothing more to press.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Shipped')
  await expect(main.getByRole('region', { name: 'The parcel' })).toContainText(
    'tracking number FIRST-1.',
  )
  await expect(main).not.toContainText('SECOND-2')
  await expect(main.getByRole('button')).toHaveText(['Download invoice'])
  await look()
}
