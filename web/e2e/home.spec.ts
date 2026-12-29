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
  const box = async (part: Locator) => (await part.boundingBox())!
  const card = await box(newest)
  const picture = await box(newest.locator('img'))
  const discount = await box(newest.getByText(/^\d+% off$/))
  const heart = await box(newest.getByRole('button', { name: /wishlist/ }))
  const inside = (part: typeof card, x: [number, number], y: [number, number]) =>
    part.x >= x[0] && part.x + part.width <= x[1] && part.y >= y[0] && part.y + part.height <= y[1]
  const middle = { x: picture.x + picture.width / 2, y: picture.y + picture.height / 2 }
  // The border of the card is one pixel wide.
  expect(Math.abs(picture.x - card.x)).toBeLessThanOrEqual(1)
  expect(Math.abs(picture.width - card.width)).toBeLessThanOrEqual(2)
  expect(inside(discount, [picture.x, middle.x], [picture.y, middle.y])).toBe(true)
  expect(inside(heart, [middle.x, picture.x + picture.width], [picture.y, middle.y])).toBe(true)
  // A press on the discount opens the product, as one anywhere else on the card.
  await newest.getByText(/^\d+% off$/).click()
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
