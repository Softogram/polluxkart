import { SHOP_NAME } from '@/lib/shop'
import { emailsTo } from './inbox'
import { expect, test } from './shop'
import { becomeShopper } from './shopper'

/** All emails have one look, so one of them stands for all. */
test('an email of ours is easy to read and to use', async ({ page, look }) => {
  const [email] = await emailsTo(await becomeShopper(page))

  await page.setContent(email!.HTML)

  await expect(page).toHaveTitle(`Confirm your email address for ${SHOP_NAME}`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Confirm your email address')
  await look()
  await page.getByRole('link', { name: 'Confirm my email address' }).click()
  await expect(page).toHaveURL(/\/verify-email/)
})
