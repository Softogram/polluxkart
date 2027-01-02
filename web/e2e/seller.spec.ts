import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'
import { put } from './shopper'

const SETTINGS = '/api/v1/admin/invoices/settings'

/** Everything is made up: the shop, its number, the email address and the mobile number. */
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

/**
 * Stands there before the admin types in the made-up contact of every run, so that what they type is a change, also
 * when an earlier run (on another device) left the same contact behind. A save that changes nothing keeps its version.
 */
const EARLIER = {
  supportEmail: 'help@example.com',
  supportPhone: '9123456780',
  grievanceOfficerName: 'Ravi Example',
  grievanceOfficerDesignation: 'Partner',
}

/** One page of each kind: the shop, signing in, an account, the cart, a page about the shop, and none at all. */
const PAGES = ['/', '/search?q=phone', '/login', '/account', '/cart', '/about', '/no-such-page']

// The page that does not exist answers 404, also with the footer below it.
test.use({ expectedErrors: [/status of 404/] })

/**
 * Saves the form of customer care, and waits until the page shows the contact as the shop keeps it: the refresh after
 * a save draws a new form. Safari breaks off a page that a test leaves, or ends on, while it still refreshes.
 */
async function saveContact(page: Page) {
  const contact = page.getByRole('region', { name: 'Customer care and complaints' })
  await contact.locator('form').evaluate((form) => form.setAttribute('data-before-the-save', ''))
  await contact.getByRole('button', { name: 'Save customer care' }).click()
  await expect(contact.getByRole('status')).toHaveText('Saved.')
  await expect(contact.locator('form[data-before-the-save]')).toHaveCount(0)
}

/** Opens customer care on the tax settings (look B of #428): a part with a contact shows it, with "Change". */
async function openContact(page: Page) {
  await page.goto('/admin/tax-settings')
  await page
    .getByRole('region', { name: 'Customer care and complaints' })
    .getByRole('button', { name: 'Change customer care and complaints' })
    .click()
}

const seller = (page: Page) =>
  page.getByRole('contentinfo').getByRole('region', { name: 'Who sells' })

/** What a shopper reads there, in order. */
async function said(page: Page): Promise<string[]> {
  return seller(page)
    .locator('h2, dt, dd')
    .evaluateAll((parts) =>
      parts.map((part) => (part as HTMLElement).innerText.replace(/\s+/g, ' ')),
    )
}

const SAID = [
  'Who sells',
  'Legal name',
  'Sample Traders',
  'Registered address',
  '1 Example Road Sample Town 226001 Uttar Pradesh',
  'GSTIN',
  '09AAAAA0000A1Z0',
  'Customer care',
  'Email',
  'care@example.com',
  'Phone',
  '98765 43210',
  'Grievance officer',
  'Name',
  'Asha Example',
  'Designation',
  'Proprietor',
  'Email',
  'care@example.com',
  'Phone',
  '98765 43210',
]

// Rows E1 to E4 of docs/design/test/issue-171-seller-details-footer.md.
test('an admin types in who sells, and every page for shoppers says it at once', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  await becomeAdmin(page)
  const before = (await (await page.request.get(SETTINGS)).json()) as {
    version: number
    contact: { version: number }
  }
  await put(page, `${SETTINGS}?version=${before.version}`, DETAILS)
  await put(page, `${SETTINGS}/contact?version=${before.contact.version}`, EARLIER)

  await openContact(page)
  const contact = page.getByRole('region', { name: 'Customer care and complaints' })
  await contact.getByLabel('Customer care email').fill('care@example.com')
  await contact.getByLabel('Customer care mobile number').fill('+91 98765-43210')
  await contact.getByLabel('Grievance officer').fill('Asha Example')
  const designation = contact.getByLabel('Their designation')
  await designation.fill('Proprietor')
  await saveContact(page)
  // As the shop keeps it.
  await expect(contact.getByLabel('Customer care mobile number')).toHaveValue('9876543210')
  await expect(page.getByText('Every page of the shop shows who sells.')).toBeVisible()
  // No page of admin has the footer of the shop.
  await expect(page.getByRole('region', { name: 'Who sells' })).toHaveCount(0)
  await look()

  // The website heard of the change: no visitor waits five minutes for it.
  await expect(async () => {
    await page.goto('/')
    expect(await said(page)).toEqual(SAID)
  }).toPass({ timeout: 10_000 })

  for (const address of PAGES) {
    await page.goto(address)
    // The cart, for one, comes after a moment in which it says that it loads.
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    await seller(page).scrollIntoViewIfNeeded()
    expect(await said(page), address).toEqual(SAID)
    await look()
  }
  const links = seller(page).getByRole('link')
  await expect(links).toHaveCount(4)
  expect(await links.evaluateAll((all) => all.map((link) => link.getAttribute('href')))).toEqual([
    'mailto:care@example.com',
    'tel:+919876543210',
    'mailto:care@example.com',
    'tel:+919876543210',
  ])

  // A stranger reads the same.
  const stranger = await browser.newPage()
  await stranger.goto('/p/no-such-product')
  expect(await said(stranger)).toEqual(SAID)
  await stranger.close()

  // Another designation reaches every page at once too, and then the made-up one comes back.
  await openContact(page)
  await designation.fill('Partner')
  await saveContact(page)
  await expect(async () => {
    await page.goto('/cart')
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    expect((await said(page))[16]).toBe('Partner')
  }).toPass({ timeout: 10_000 })
  await openContact(page)
  await designation.fill('Proprietor')
  await saveContact(page)
})
