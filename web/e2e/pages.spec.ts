import { SHOP_NAME } from '@/lib/shop'
import { expect, test } from './shop'

for (const [address, heading] of [
  ['/', 'Electronics online in India'],
  ['/about', `About ${SHOP_NAME}`],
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
    await expect(page.getByRole('banner').getByRole('searchbox')).toBeVisible()
    await expect(page.getByRole('contentinfo')).toBeVisible()
  })
}

test.describe('an address that does not exist', () => {
  test.use({ expectedErrors: [/status of 404/] })

  test('leads back to the shop', async ({ page, look }) => {
    await page.goto('/nothing-here')
    await look()
    // This one is found missing by the page itself, and not by the list of addresses.
    await page.goto('/search?q=phone&page=0')
    await expect(page.getByText('We could not find this page')).toBeVisible()
    await expect(page.getByRole('banner')).toBeVisible()
    await look()

    await page.getByRole('link', { name: 'Go to the shop' }).click()

    await expect(page).toHaveURL('/')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Electronics online in India')
  })
})
