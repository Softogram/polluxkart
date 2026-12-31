import type { Page } from '@playwright/test'
import { codeOf, makeAdmin } from './authenticator'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD } from './shopper'

const title = (page: Page) => page.getByRole('heading', { level: 1 })

async function enterPassword(page: Page, email: string) {
  await expect(title(page)).toHaveText('Sign in')
  await page.getByLabel('Email address').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')
}

async function enterCode(page: Page, code: string) {
  await page.getByLabel('Code from your app').fill(code)
  await page.keyboard.press('Enter')
}

test.describe('the admin area', () => {
  test.use({ expectedErrors: [/status of 40[04]/] })

  test('opens with a password and a code from a phone', async ({ page, look }) => {
    // The command starts a second copy of the API.
    test.slow()
    const email = await becomeShopper(page)
    makeAdmin(email)

    // The command has signed them out.
    await page.goto('/admin')
    await enterPassword(page, email)
    await expect(title(page)).toHaveText('Set up your authenticator app')
    await look()
    await page.getByRole('button', { name: 'I have an app' }).click()
    const key = (await page.locator('code').textContent())!
    await look()
    const code = codeOf(key)
    await enterCode(page, code)

    await expect(page).toHaveURL('/admin')
    await expect(page.getByRole('main').getByText(`Signed in as ${email}`)).toBeVisible()
    await look()

    // The next day.
    await page.context().clearCookies()
    await page.goto('/admin')
    await enterPassword(page, email)
    await expect(title(page)).toHaveText('Enter your code')
    await enterCode(page, code)
    await expect(
      page.getByText('This code is not right, or you have used it already.'),
    ).toBeVisible()
    await look()
    // Their own account is closed too, until the code is right.
    await page.goto('/account')
    await expect(page).toHaveURL('/login/code?next=%2Faccount')
    // A phone may be up to half a minute ahead.
    await enterCode(page, codeOf(key, 30))
    await expect(page).toHaveURL('/account')
    await expect(page.getByText(email)).toBeVisible()
  })

  test('does not exist for a shopper', async ({ page }) => {
    await becomeShopper(page)

    await page.goto('/admin')
    await expect(page.getByRole('link', { name: 'Go to the shop' })).toBeVisible()

    await page.goto('/login/code?next=/account')
    await expect(page).toHaveURL('/account')
  })
})
