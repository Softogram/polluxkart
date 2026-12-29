import type { Locator } from '@playwright/test'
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

  // B3 of issue 408: the picture reaches the card's edges, with the discount on its top left corner and the heart on
  // its top right one.
  await newest.evaluate((card) => card.scrollIntoView({ block: 'center' }))
  const box = async (part: Locator) => (await part.boundingBox())!
  const card = await box(newest)
  const picture = await box(newest.locator('img'))
  const discount = await box(newest.getByText(/^\d+% off$/))
  const heart = await box(newest.getByRole('button', { name: /wishlist/ }))
  const within = (gap: number, most: number) => expect(gap > -1 && gap <= most, `${gap}`).toBe(true)
  // The border of the card is one pixel wide.
  within(picture.x - card.x, 1)
  within(card.width - picture.width, 2)
  within(discount.x - picture.x, 16)
  within(discount.y - picture.y, 16)
  within(picture.x + picture.width - (heart.x + heart.width), 16)
  within(heart.y - picture.y, 16)
  // Side by side, and both in the upper half of the picture.
  expect(discount.x + discount.width).toBeLessThan(heart.x)
  expect(Math.max(discount.y + discount.height, heart.y + heart.height)).toBeLessThan(
    picture.y + picture.height / 2,
  )
  // A press on the discount opens the product, as one anywhere else on the card: the card's link lies over it.
  await page.mouse.click(discount.x + discount.width / 2, discount.y + discount.height / 2)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name)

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
