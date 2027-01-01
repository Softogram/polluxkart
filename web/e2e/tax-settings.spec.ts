import type { Page } from '@playwright/test'
import { listed, openArea } from './admin-frame'
import { becomeAdmin } from './authenticator'
import { painted } from './painter'
import { expect, test } from './shop'
import { put } from './shopper'

const SETTINGS = '/api/v1/admin/invoices/settings'
const SIGNATURE = `${SETTINGS}/signature`

// The browser writes down that the API refused the wrong number.
test.use({ expectedErrors: [/status of 400/] })

/** Everything on the page is made up, the number too. */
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

/** Through the API. The shop keeps its details for ever once they are there, so each run begins with these. */
async function begin(admin: Page) {
  const { version } = (await (await admin.request.get(SETTINGS)).json()) as { version: number }
  await put(admin, `${SETTINGS}?version=${version}`, DETAILS)
}

test('an admin types in the tax details and the signature, and the history says who did it', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await becomeAdmin(page)
  await begin(page)
  try {
    await page.goto('/admin')
    await openArea(page, 'Tax settings')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Tax settings')
    await look()

    // Look B of #428: each part shows what is there now, and opens in place with "Change".
    const details = page.getByRole('region', { name: 'On every invoice' })
    await details.getByRole('button', { name: 'Change on every invoice' }).click()
    const said = details.getByRole('status')
    const gstin = details.getByLabel('GSTIN', { exact: true })
    const save = details.getByRole('button', { name: 'Save the details' })

    // One wrong letter, which the last character of the number gives away.
    await gstin.fill('09AAAAB0000A1Z0')
    await save.click()
    await expect(details.getByText(/compare it with the GST certificate/)).toBeVisible()
    await expect(gstin).toBeFocused()
    await look()

    await gstin.fill(' 09aaaaa0000a2zz ')
    await details.getByLabel('Legal name', { exact: true }).fill('Sample Traders and Sons')
    await save.click()
    await expect(said).toHaveText('Saved.')
    // As the shop keeps it.
    await expect(gstin).toHaveValue('09AAAAA0000A2ZZ')
    await look()

    await giveASignature(page)
    await look()

    await page.reload()
    await expect(page.getByText('Everything that an invoice needs is here.')).toBeVisible()
    // Closed again, with what the shop keeps now.
    await expect(details).toContainText('Sample Traders and Sons')
    await expect(details).toContainText('09AAAAA0000A2ZZ')

    await findItInTheHistory(page, admin)
    await look()

    await nobodyElseGetsTheSignature(await browser.newPage())
  } finally {
    await begin(page)
  }
})

/** Paints a new one each time, because the same picture once more changes nothing. */
async function giveASignature(page: Page) {
  const signature = page.getByRole('region', { name: 'The signature' })
  // Closed when an earlier run left a signature, open when there is none yet.
  const change = signature.getByRole('button', { name: 'Change the signature' })
  if ((await change.count()) > 0) await change.click()
  const chosen = signature.getByLabel('Picture of the signature')
  const save = signature.getByRole('button', { name: 'Save the signature' })

  await chosen.setInputFiles({
    name: 'small.png',
    mimeType: 'image/png',
    buffer: await painted(page, 'image/png', 199, 80),
  })
  await save.click()
  await expect(signature.getByText(/One side needs at least 200 pixels/)).toBeVisible()

  const height = 200 + Math.floor(Math.random() * 400)
  await chosen.setInputFiles({
    name: 'signature.png',
    mimeType: 'image/png',
    buffer: await painted(page, 'image/png', 1200, height),
  })
  await save.click()
  await expect(signature.getByRole('status')).toHaveText('Saved.')
  await expect(chosen).toHaveValue('')
  // It has arrived, and as small as an invoice needs it.
  const picture = signature.getByRole('img', { name: 'The signature that invoices carry' })
  await expect
    .poll(() => picture.evaluate((image: HTMLImageElement) => image.naturalWidth))
    .toBe(600)
  await expect
    .poll(() => picture.evaluate((image: HTMLImageElement) => image.naturalHeight))
    .toBe(Math.round(height / 2))
}

async function findItInTheHistory(page: Page, admin: string) {
  // Other tests make changes too, each as an admin of its own.
  const own = listed(page.getByRole('main'), /^Changes of /).filter({ hasText: admin })
  for (const [action, words] of [
    ['TAX_SETTINGS_CHANGED', 'from Sample Traders to Sample Traders and Sons'],
    ['TAX_SIGNATURE_CHANGED', 'to the picture '],
  ] as const) {
    // An entry is written a moment after its change.
    await expect(async () => {
      await page.goto(`/admin/audit?action=${action}`)
      await expect(own.filter({ hasText: words })).toHaveCount(1, { timeout: 1000 })
    }).toPass()
  }
}

async function nobodyElseGetsTheSignature(stranger: Page) {
  expect((await stranger.request.get(SIGNATURE)).status()).toBe(401)
  await stranger.close()
}
