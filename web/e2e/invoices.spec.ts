import type { Browser } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'
import { becomeShopper } from './shopper'

const INVOICES = '/api/v1/admin/invoices'

// Nothing issues an invoice before an order is shipped (#149), so this looks for one that no shop ever has: no
// financial year ends in 99 after beginning in 00. The rows of the list are in the tests of the page and of the API.
const NOBODY_HAS_IT = 'ZZZ/00-99/999999'
const PDF = `${INVOICES}/${NOBODY_HAS_IT}/pdf`
// The same for a credit note, whose numbers all begin with CN (#388).
const CREDIT_NOTE_PDF = `${INVOICES}/CN/00-99/999999/pdf`

test('an admin looks for an invoice by its number and its day', async ({ page, look, browser }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  await becomeAdmin(page)

  await page.goto('/admin')
  await page
    .getByRole('navigation', { name: 'Admin' })
    .getByRole('link', { name: 'Invoices' })
    .click()
  await expect(page).toHaveURL('/admin/invoices')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Invoices')
  await look()

  await page.goto(`/admin/invoices?${new URLSearchParams({ number: NOBODY_HAS_IT })}`)
  await expect(page.getByRole('heading', { name: 'Nothing matches your filters' })).toBeVisible()
  await look()

  // A day is one more filter, and the number stays in its field.
  const search = page.getByRole('search')
  await expect(search.getByLabel('Invoice or credit note number')).toHaveValue(NOBODY_HAS_IT)
  await search.getByLabel('Until').fill('2026-12-31')
  await search.getByRole('button', { name: 'Search' }).click()
  await expect(page.getByRole('link', { name: 'Take away Until 31 December 2026' })).toBeVisible()
  await page.getByRole('link', { name: `Take away Number with ${NOBODY_HAS_IT}` }).click()
  await expect(page).toHaveURL('/admin/invoices?to=2026-12-31')

  expect((await page.request.get(PDF)).status()).toBe(404)
  expect((await page.request.get(CREDIT_NOTE_PDF)).status()).toBe(404)
  await nobodyElseGetsTheList(browser)
})

async function nobodyElseGetsTheList(browser: Browser) {
  const other = await browser.newPage()
  expect((await other.request.get(INVOICES)).status()).toBe(401)
  expect((await other.request.get(PDF)).status()).toBe(401)
  expect((await other.request.get(CREDIT_NOTE_PDF)).status()).toBe(401)
  await becomeShopper(other)
  expect((await other.request.get(INVOICES)).status()).toBe(403)
  expect((await other.request.get(PDF)).status()).toBe(403)
  expect((await other.request.get(CREDIT_NOTE_PDF)).status()).toBe(403)
  await other.close()
}
