import type { Page } from '@playwright/test'
import { onlyEverywhereElse } from './areas'
import { painted } from './painter'
import { sell } from './shelf'
import { expect } from './shop'
import { becomeShopper, post, postOnce, put } from './shopper'

/** The number of an order, such as PK2612-00042. */
export const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const PLACED = new RegExp(`/orders/${NUMBER.source}/confirmation$`)
const PAY_PAGE = new RegExp(`/orders/${NUMBER.source}/pay$`)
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

/** Today in India as the API names a day, such as "2027-01-02": the day of a delivery recorded now (#455). */
export const todayInIndia = () =>
  new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Kolkata',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(new Date())

/** A day as the API names it, such as "2027-01-02", as the shop writes it: "2 January 2027". */
export const dayInWords = (day: string) =>
  new Intl.DateTimeFormat('en-IN', {
    timeZone: 'UTC',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  }).format(new Date(`${day}T00:00:00Z`))

/** The day after a day as the API names it. */
export const dayAfter = (day: string) =>
  new Date(Date.parse(`${day}T00:00:00Z`) + 86_400_000).toISOString().slice(0, 10)

/** A courier that an admin added, by its id and its name. */
export interface Courier {
  id: string
  name: string
}

/**
 * The shop issues an invoice only with all its details and a signature. It keeps them for ever once they are there,
 * so they are typed in only when they are missing, and the signature that the browser paints is a JPEG of its own.
 */
export async function invoicesCanBeIssued(admin: Page) {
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
export async function onSale(admin: Page, own: string): Promise<string> {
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
export async function aCourier(admin: Page, name: string): Promise<Courier> {
  const added = await post(admin, '/api/v1/admin/shipping/couriers', {
    name,
    trackingPage: TRACKING_PAGE,
  })
  const { id } = (await added.json()) as { id: string }
  return { id, name }
}

/** A new shopper orders the charger in cash, or one of each of several products (#454). */
export async function ordered(shopper: Page, ...skus: string[]) {
  await shopper.context().clearCookies()
  const email = await becomeShopper(shopper)
  await post(shopper, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  for (const sku of skus) await post(shopper, '/api/v1/cart/items', { sku, quantity: 1 })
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

/**
 * A new shopper orders the charger online, and pays it at the stand-in for Razorpay with a card (#152). With more units,
 * a parcel worth more than an e-way bill's limit (#431).
 */
export async function orderedOnline(shopper: Page, sku: string, units = 1) {
  await shopper.context().clearCookies()
  const email = await becomeShopper(shopper)
  await post(shopper, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(shopper, '/api/v1/cart/items', { sku, quantity: units })
  await shopper.goto('/checkout')
  await shopper
    .getByRole('main')
    .getByRole('region', { name: 'What it costs' })
    .getByRole('button', { name: 'Place order' })
    .click()
  await expect(shopper).toHaveURL(PAY_PAGE)
  const number = NUMBER.exec(shopper.url())![0]
  const paying = shopper.frameLocator('iframe[title="Razorpay"]')
  await paying.getByLabel('Card').check()
  await paying.getByRole('button', { name: 'Pay', exact: true }).click()
  await expect(shopper).toHaveURL(PLACED)
  return { email, number }
}
