import { listed } from './admin-frame'
import { becomeAdmin } from './authenticator'
import { ownLetters } from './shelf'
import { expect, test } from './shop'

test.describe('a courier', () => {
  // The refused tracking page is an answer of 400, which the browser writes into its console.
  test.use({ expectedErrors: [/status of 400/] })

  test('an admin adds a courier, tries a tracking number, hides it and offers it again', async ({
    page,
    look,
  }) => {
    // The command that makes somebody an admin starts a second copy of the API.
    test.slow()
    const title = page.getByRole('heading', { level: 1 })
    // The shop keeps its couriers between two runs, and never deletes one.
    const name = `Swift ${ownLetters()}`
    await becomeAdmin(page)

    await page.goto('/admin/couriers')
    await expect(title).toHaveText('Couriers')
    await look()
    await page.getByRole('main').getByRole('link', { name: 'Add a courier' }).click()
    await expect(title).toHaveText('Add a courier')
    await look()
    await page.getByLabel('Name', { exact: true }).fill(name)
    await page
      .getByLabel('Tracking page (optional)', { exact: true })
      .fill('http://courier.example/track?awb={number}')
    await page.getByRole('button', { name: 'Add the courier' }).click()
    await expect(page.getByText(/^A tracking page begins with https:\/\//)).toBeVisible()
    await expect(page.getByLabel('Tracking page (optional)', { exact: true })).toHaveAttribute(
      'aria-invalid',
      'true',
    )
    await look()
    await page
      .getByLabel('Tracking page (optional)', { exact: true })
      .fill('https://courier.example/track?awb={number}')
    await page.getByRole('button', { name: 'Add the courier' }).click()

    await expect(title).toHaveText(name)
    await look()
    const result = page.getByRole('status').filter({ hasText: 'What shoppers read' })
    await page.getByLabel('Tracking number', { exact: true }).fill('AB/12 34')
    await page.getByRole('button', { name: 'Show the link' }).click()
    // A slash and a space of the number are encoded, so the address keeps its parts.
    const link = result.getByRole('link', {
      name: 'https://courier.example/track?awb=AB%2F12%2034',
    })
    await expect(link).toHaveAttribute('target', '_blank')
    await expect(link).toHaveAttribute('rel', 'noreferrer')
    await expect(result).toContainText(`${name}, tracking number AB/12 34`)
    await look()

    await page
      .getByLabel('Tracking page (optional)', { exact: true })
      .fill('https://courier.example/t/{number}')
    await page.getByRole('button', { name: 'Save' }).click()
    await expect(page.getByText('Saved.')).toBeVisible()
    await page.getByRole('button', { name: 'Show the link' }).click()
    await expect(
      result.getByRole('link', { name: 'https://courier.example/t/AB%2F12%2034' }),
    ).toBeVisible()

    await page.getByRole('button', { name: 'Hide the courier' }).click()
    await expect(page.getByRole('heading', { name: 'This courier is hidden' })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Offer the courier again' })).toBeVisible()
    await look()

    // Look B of #428: back by where you are, and the couriers as a table on a laptop and cards on a phone.
    await page
      .getByRole('navigation', { name: 'Where you are' })
      .getByRole('link', { name: 'Couriers' })
      .click()
    await expect(title).toHaveText('Couriers')
    const row = listed(page.getByRole('main'), 'Couriers, the offered ones first').filter({
      hasText: name,
    })
    await expect(row).toContainText('Hidden')
    await look()
    await row.getByRole('link', { name: `Change ${name}` }).click()
    await page.getByRole('button', { name: 'Offer the courier again' }).click()
    await expect(page.getByRole('button', { name: 'Hide the courier' })).toBeVisible()

    await page.getByRole('link', { name: 'Everything done to this courier' }).click()
    await expect(page).toHaveURL(/\/admin\/audit\?subject=/)
    // The address changes before the page has come. A reload before then breaks off its loading.
    await expect(page.getByText('Only what was done to one thing.')).toBeVisible()
    const entries = listed(page.getByRole('main'), /^Changes of /)
    // An entry is written a moment after its change.
    await expect(async () => {
      await page.reload()
      await expect(entries).toHaveCount(4, { timeout: 1000 })
    }).toPass()
    await expect(entries.nth(0)).toContainText('Courier offered for new parcels again')
    await expect(entries.nth(1)).toContainText('Courier hidden from new parcels')
    await expect(entries.nth(2)).toContainText('Courier changed')
    await expect(entries.nth(2)).toContainText('https://courier.example/t/{number}')
    await expect(entries.nth(3)).toContainText('Courier added')
    await look()
    await entries.nth(3).getByRole('link', { name: 'The courier' }).click()
    await expect(title).toHaveText(name)
  })
})

test.describe('a courier without a tracking page', () => {
  test('gives shoppers its name and the number', async ({ page, look }) => {
    test.slow()
    const title = page.getByRole('heading', { level: 1 })
    const name = `Town Post ${ownLetters()}`
    await becomeAdmin(page)

    await page.goto('/admin/couriers/new')
    await page.getByLabel('Name', { exact: true }).fill(name)
    await page.getByRole('button', { name: 'Add the courier' }).click()
    await expect(title).toHaveText(name)

    await page.getByLabel('Tracking number', { exact: true }).fill('EE123456789IN')
    await page.getByRole('button', { name: 'Show the link' }).click()
    const result = page.getByRole('status').filter({ hasText: 'What shoppers read' })
    await expect(result).toContainText(`${name}, tracking number EE123456789IN`)
    await expect(result).toContainText('No link: this courier has no tracking page here')
    await expect(result.getByRole('link')).toHaveCount(0)
    await look()

    await page
      .getByRole('navigation', { name: 'Where you are' })
      .getByRole('link', { name: 'Couriers' })
      .click()
    const row = listed(page.getByRole('main'), 'Couriers, the offered ones first').filter({
      hasText: name,
    })
    await expect(row).toContainText('The name and the number, no link')
  })
})
