import { SHOP_NAME } from '@/lib/shop'
import { asAnAppShows, emailsTo } from './inbox'
import { expect, test } from './shop'
import { becomeShopper } from './shopper'

/** All emails have one look, so one of them stands for all. */
test('an email of ours is easy to read and to use', async ({ page, look }) => {
  const [email] = await emailsTo(await becomeShopper(page))

  // The logo travels inside the email, so that it loads nothing from anywhere.
  expect(email!.Inline).toEqual([
    expect.objectContaining({ ContentID: 'logo', ContentType: 'image/png', FileName: 'logo.png' }),
  ])
  await page.setContent(await asAnAppShows(email!))
  // Its text is empty, because the name stands beside it, so it has no role to find it by.
  const logo = page.locator('img')
  await expect(logo).toHaveCount(1)
  expect(await logo.evaluate((picture: HTMLImageElement) => picture.naturalWidth)).toBe(108)

  await expect(page).toHaveTitle(`Confirm your email address for ${SHOP_NAME}`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Confirm your email address')
  await look()
  await page.getByRole('link', { name: 'Confirm my email address' }).click()
  await expect(page).toHaveURL(/\/verify-email/)
})
