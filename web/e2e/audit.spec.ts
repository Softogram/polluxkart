import { listed, openArea } from './admin-frame'
import { becomeAdmin } from './authenticator'
import { isBesideThePage } from './filters'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'

test.describe('the history of changes', () => {
  test('an admin changes a price, and finds who did it and what it was before', async ({
    page,
    look,
  }) => {
    // The command that makes somebody an admin starts a second copy of the API.
    test.slow()
    const admin = await becomeAdmin(page)
    const own = ownLetters()
    const product = await sell(page, {
      name: `Ledger ${own}`,
      modelNumber: `L-${own}`,
      category: `Phones ${own}`,
      brand: `Acme ${own}`,
      pricePaise: 1_299_900,
    })
    await product.changePrice(1_199_900)

    await page.goto('/admin')
    await openArea(page, 'History of changes')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('History of changes')
    await page.getByLabel('What happened').selectOption('Version of a product changed')
    // Other tests make changes at the same time, each as an admin of its own.
    await page.getByLabel('Who').selectOption({ label: admin })
    await page.getByRole('button', { name: 'Search' }).click()
    await expect(page).toHaveURL(/action=SKU_CHANGED/)

    // Look B of #428: a table for each day on a laptop, a list for each day on a phone.
    const entries = listed(page.getByRole('main'), /^Changes of /)
    // An entry is written a moment after its change.
    await expect(async () => {
      await page.reload()
      await expect(entries).toHaveCount(1, { timeout: 1000 })
    }).toPass()
    const change = entries.first()
    await expect(change).toContainText('Version of a product changed')
    await expect(change).toContainText(admin)
    await expect(change.getByRole('definition')).toHaveText('from ₹12,999 to ₹11,999')
    await look()

    // On a laptop, the link stands behind "More" at the end of the row.
    if (isBesideThePage(page)) await change.locator('summary').click()
    await change.getByRole('link', { name: 'Everything done to it' }).click()
    await expect(page.getByText('Only what was done to one thing.')).toBeVisible()
    await expect(entries).toHaveCount(2)
    await expect(entries.nth(1)).toContainText('Version of a product added')
    await expect(entries.nth(1)).toContainText('₹12,999')
    await look()
    await page.getByRole('link', { name: 'Show everything' }).click()
    await expect(page).toHaveURL('/admin/audit')
  })

  test('the page of an account leads to everything that was done to it', async ({ page, look }) => {
    test.slow()
    const admin = await becomeAdmin(page)

    await page.goto('/admin/users?role=ADMIN')
    await page.getByRole('link', { name: admin }).click()
    await page.getByRole('link', { name: 'Everything done to this account' }).click()
    await expect(page).toHaveURL(/\/admin\/audit\?subject=/)
    // The address changes before the page has come. A reload before then breaks off its loading,
    // and WebKit writes "Load failed" (#148).
    await expect(page.getByText('Only what was done to one thing.')).toBeVisible()

    const made = listed(page.getByRole('main'), /^Changes of /).filter({
      hasText: 'Made an admin',
    })
    await expect(async () => {
      await page.reload()
      await expect(made).toBeVisible({ timeout: 1000 })
    }).toPass()
    await expect(made).toContainText("A command on the shop's computer")
    await expect(made).toContainText('from Shopper to Admin')
    await look()
  })

  test('a filter that leaves nothing says so, and leads back to everything', async ({
    page,
    look,
  }) => {
    test.slow()
    await becomeAdmin(page)

    await page.goto('/admin/audit?action=PINCODES_IMPORTED&from=2099-01-01')
    await expect(page.getByRole('heading', { name: 'Nothing matches your filters' })).toBeVisible()
    await look()
    await page.getByRole('link', { name: 'Clear filters' }).click()

    await expect(page).toHaveURL('/admin/audit')
    await expect(page.getByText('The newest first')).toBeVisible()
  })
})
