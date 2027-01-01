import { openArea } from './admin-frame'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'
import { becomeShopper, signInElsewhere } from './shopper'

test.describe('the accounts', () => {
  test.use({ expectedErrors: [/status of 401/] })

  test('an admin finds a shopper by a part of their address, disables the account, and enables it again', async ({
    page,
    look,
    browser,
  }) => {
    // The command that makes somebody an admin starts a second copy of the API.
    test.slow()
    const shopperPage = await browser.newPage()
    const shopper = await becomeShopper(shopperPage)
    await shopperPage.close()
    const phone = await signInElsewhere(browser, shopper)
    const admin = await becomeAdmin(page)

    await page.goto('/admin')
    await openArea(page, 'Accounts')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Accounts')
    await look()

    // The part before the @ is new for each test, and other tests leave accounts behind.
    await page.getByLabel('Email address or name').fill(shopper.split('@')[0]!.toUpperCase())
    await page.getByRole('button', { name: 'Search' }).click()
    await expect(page.getByText('One account, the newest first')).toBeVisible()
    await look()
    await page.getByRole('link', { name: shopper }).click()

    // Look B of #428: the name is the title, and the email address stands in "How they sign in".
    const signIn = page.getByRole('region', { name: 'How they sign in' })
    await expect(signIn).toContainText(shopper)
    await expect(signIn.getByText('Shopper', { exact: true })).toBeVisible()
    await look()
    await page.getByRole('button', { name: 'Disable this account' }).click()
    const question = page.getByRole('alertdialog', { name: 'Disable this account?' })
    await expect(question).toContainText(`${shopper} is signed out everywhere at once`)
    await question.getByRole('button', { name: 'Disable the account' }).click()

    await expect(page.getByText('Disabled. They are signed out everywhere.')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Enable this account' })).toBeVisible()
    await look()
    // Signed out on the next visit, without anything to do on the phone.
    await phone.reload()
    await expect(phone).toHaveURL(/\/login\?next=%2Faccount$/)

    await page.getByRole('button', { name: 'Enable this account' }).click()
    await expect(page.getByText('Enabled. They can sign in again.')).toBeVisible()
    await phone.close()
    const again = await signInElsewhere(browser, shopper)
    await again.close()

    // An admin's own account offers no change.
    await page.goto('/admin/users?role=ADMIN')
    await page.getByRole('link', { name: admin }).click()
    await expect(page.getByRole('region', { name: 'How they sign in' })).toContainText(admin)
    await expect(
      page.getByText(/added and removed with a command on the shop's computer/),
    ).toBeVisible()
    await expect(page.getByRole('main').getByRole('button')).toHaveCount(0)
    await look()
  })

  test('a filter that leaves nothing says so, and leads back to every account', async ({
    page,
    look,
  }) => {
    test.slow()
    await becomeAdmin(page)

    await page.goto('/admin/users?text=nobody-has-this-address&status=DISABLED')
    await expect(page.getByRole('heading', { name: 'Nothing matches your filters' })).toBeVisible()
    await look()
    await page.getByRole('link', { name: 'Clear filters' }).click()

    await expect(page).toHaveURL('/admin/users')
    await expect(page.getByText(/accounts?, the newest first/)).toBeVisible()
  })
})
