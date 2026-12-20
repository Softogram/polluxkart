import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'

test('what an admin puts on sale stands on the front page, and so does its new price', async ({
  page,
  browser,
  look,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const name = `Pocket ${own}`
  const category = `Kind ${own}`
  const newest = page.getByRole('region', { name: 'New in the shop' }).getByRole('article').first()
  // The API tells the website a moment after something was saved.
  const opensWith = (text: string) =>
    expect(async () => {
      await page.goto('/')
      expect(await newest.textContent()).toContain(text)
    }).toPass()

  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const { changePrice } = await sell(admin, {
    name,
    modelNumber: `PK-${own}`,
    category,
    brand: `Brand ${own}`,
    pricePaise: 999_900,
  })
  await opensWith(name)
  await expect(newest).toContainText('₹9,999')
  await look()

  await changePrice(899_900)
  await admin.close()
  await opensWith('₹8,999')
  await expect(newest).toContainText(name)

  await page
    .getByRole('region', { name: 'Shop by category' })
    .getByRole('link', { name: category })
    .click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(category)
  await page.getByRole('article').getByRole('link', { name }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name)
  await expect(page.getByRole('main')).toContainText('₹8,999')
})
