import { expect, test } from './shop'

for (const [address, heading] of [
  ['/', 'PolluxKart'],
  ['/about', 'About PolluxKart'],
  ['/search', 'Search'],
  ['/login', 'Sign in'],
  ['/register', 'Create your account'],
  ['/verify-email', 'Confirm your email address'],
  ['/forgot-password', 'Forgot your password?'],
  ['/reset-password', 'Choose a new password'],
  // It leads to the sign-in page. admin.spec.ts goes further.
  ['/admin', 'Sign in'],
] as const) {
  test(`${address} opens and is easy to use`, async ({ page }) => {
    await page.goto(address)

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(heading)
  })
}

test.describe('an address that does not exist', () => {
  test.use({ expectedErrors: [/status of 404/] })

  test('leads back to the shop', async ({ page, look }) => {
    await page.goto('/nothing-here')
    await look()

    await page.getByRole('link', { name: 'Go to the shop' }).click()

    await expect(page).toHaveURL('/')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('PolluxKart')
  })
})
