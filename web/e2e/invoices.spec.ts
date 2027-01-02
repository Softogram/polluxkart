import { readFile } from 'node:fs/promises'
import { listed, openArea, sendSearch, showFields } from './admin-frame'
import type { Browser, Locator, Page } from '@playwright/test'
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
// The page of the numbers for the accountant (#158).
const EXPORT = '/admin/invoices/gstr-1'

test('an admin looks for an invoice by its number and its day', async ({ page, look, browser }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  await becomeAdmin(page)

  await page.goto('/admin')
  await openArea(page, 'Invoices')
  await expect(page).toHaveURL('/admin/invoices')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Invoices')
  await look()

  await page.goto(`/admin/invoices?${new URLSearchParams({ number: NOBODY_HAS_IT })}`)
  await expect(page.getByRole('heading', { name: 'Nothing matches your filters' })).toBeVisible()
  await look()

  // A day is one more filter, and the number stays in its field.
  const search = page.getByRole('search')
  await expect(search.getByLabel('Invoice, credit note or challan number')).toHaveValue(
    NOBODY_HAS_IT,
  )
  // On a phone the days stand behind "Days" (#424).
  await showFields(page, 'Days')
  await look()
  await search.getByLabel('Until').fill('2026-12-31')
  await sendSearch(page, 'Show the invoices')
  await expect(page.getByRole('link', { name: 'Take away Until 31 December 2026' })).toBeVisible()
  await page.getByRole('link', { name: `Take away Number with ${NOBODY_HAS_IT}` }).click()
  await expect(page).toHaveURL('/admin/invoices?to=2026-12-31')

  expect((await page.request.get(PDF)).status()).toBe(404)
  expect((await page.request.get(CREDIT_NOTE_PDF)).status()).toBe(404)
  await nobodyElseGetsTheList(browser)
})

// U1, U2 and U3 of docs/design/test/issue-158-gstr1-export.md. What the file says is in the tests of the API.
test('an admin downloads the numbers of a month and of a quarter for the accountant', async ({
  page,
  look,
}) => {
  test.slow()
  await becomeAdmin(page)
  await page.goto('/admin/invoices')
  await page.getByRole('main').getByRole('link', { name: 'Numbers for your accountant' }).click()
  await expect(page).toHaveURL(EXPORT)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Numbers for your accountant')
  await look()

  // The last month that is over is chosen already.
  expect(await downloaded(page)).toMatch(/^gstr-1-20\d\d-(0[1-9]|1[0-2])\.zip$/)

  const list = page.getByLabel('Month or quarter')
  const quarter = await list.locator('optgroup').nth(1).locator('option').first().innerText()
  expect(quarter).toContain('(not over)')
  await list.selectOption({ label: quarter })
  expect(await downloaded(page)).toMatch(
    /^gstr-1-20\d\d-(01|04|07|10)-to-20\d\d-(03|06|09|12)\.zip$/,
  )
  await expect(page.getByText('The file is downloading.')).toBeVisible()

  await page.setViewportSize({ width: 320, height: 640 })
  expect(await cutOff(list), 'choices that the narrowest phone cuts off').toEqual([])

  // Each download is one entry in the history.
  await page.goto('/admin/audit?action=GSTR1_EXPORTED')
  // A row of the table on a laptop, a card on a phone (look B of #428).
  await expect(
    listed(page.getByRole('main'), /^Changes of /)
      .first()
      .getByRole('link', { name: 'Numbers for your accountant' }),
  ).toBeVisible()
  await look()
})

/** Presses the button, and gives the name of the file, once it holds a ZIP. */
async function downloaded(page: Page): Promise<string> {
  const coming = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Download the numbers' }).click()
  const file = await coming
  const start = (await readFile(await file.path())).subarray(0, 2).toString('latin1')
  expect(start, 'every ZIP begins with these letters').toBe('PK')
  return file.suggestedFilename()
}

/** The choices whose words are wider than the box, whatever today's month is: each one is "not over" once. */
const cutOff = (list: Locator) =>
  list.evaluate((element) => {
    const select = element as HTMLSelectElement
    const style = getComputedStyle(select)
    const room = select.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight)
    const pen = document.createElement('canvas').getContext('2d')!
    pen.font = `${style.fontWeight} ${style.fontSize} ${style.fontFamily}`
    return [...select.options]
      .map(({ text }) => `${text.replace(' (not over)', '')} (not over)`)
      .filter((text) => pen.measureText(text).width > room)
  })

async function nobodyElseGetsTheList(browser: Browser) {
  const other = await browser.newPage()
  expect((await other.request.get(INVOICES)).status()).toBe(401)
  expect((await other.request.get(PDF)).status()).toBe(401)
  expect((await other.request.get(CREDIT_NOTE_PDF)).status()).toBe(401)
  expect((await other.request.get(EXPORT)).url()).toContain('/login?next=')
  await becomeShopper(other)
  expect((await other.request.get(INVOICES)).status()).toBe(403)
  expect((await other.request.get(PDF)).status()).toBe(403)
  expect((await other.request.get(CREDIT_NOTE_PDF)).status()).toBe(403)
  expect((await other.request.get(EXPORT)).status()).toBe(404)
  await other.close()
}
