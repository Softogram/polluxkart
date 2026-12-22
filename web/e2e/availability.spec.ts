import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { postOnce } from './shopper'

const STOCK = '/api/v1/admin/inventory/stock'

/** The id of the version of a product that has this choice. */
async function versionWith(admin: Page, product: string, choice: string): Promise<string> {
  const answer = await admin.request.get(`/api/v1/admin/catalog/products/${product}`)
  const { skus } = (await answer.json()) as { skus: { id: string; options: object }[] }
  return skus.find(({ options }) => Object.values(options).includes(choice))!.id
}

/** What the page says to search engines about the stock of the version that it shows. */
const availabilityFor = (page: Page) =>
  page
    .locator('script[type="application/ld+json"]')
    .evaluate(
      (script) =>
        (JSON.parse(script.textContent) as { '@graph': { offers?: { availability?: string } }[] })[
          '@graph'
        ][0]!.offers?.availability,
    )

test('a shopper sees at once whether a version is in stock, and can still choose one that is not', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = await add(admin, 'categories', { name: `Phones ${own}` })
  const colour = await add(admin, `categories/${category}/fields`, {
    ...{ kind: 'CHOICE', label: 'Colour', group: 'Body', unit: null, choices: ['Black', 'Green'] },
    ...{ filterable: true, comparable: true, variant: true },
  })
  const { id } = await sell(admin, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category: { id: category },
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
    versions: [
      { options: { [colour]: 'Black' }, pricePaise: 999_900 },
      { options: { [colour]: 'Green' }, pricePaise: 1_049_900 },
    ],
  })
  const black = await versionWith(admin, id, 'Black')
  const address = `/p/zorvex-${own}-pocket-${own}`
  const main = page.getByRole('main')
  // The region of the stock, and not those of the price or of the heart.
  const stock = main.getByRole('status').filter({ hasText: /^(In|Out of) stock$/ })
  const green = main.getByRole('group', { name: 'Colour' }).getByRole('link', { name: /^Green/ })

  // A new product was never received, so nothing of it can be bought.
  await page.goto(address)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Pocket ${own}`)
  await expect(stock).toHaveText('Out of stock')
  await expect(green).toHaveText('GreenOut of stock')
  expect(await availabilityFor(page)).toBe('https://schema.org/OutOfStock')
  await expect(main).not.toContainText(/left|hurry/i)
  await look()

  // The next visit after a receipt shows it, without waiting for anything.
  await postOnce(admin, `${STOCK}/${black}/receipts`, { quantity: 2 })
  await page.reload()
  await expect(stock).toHaveText('In stock')
  await expect(green).toHaveText('GreenOut of stock')
  expect(await availabilityFor(page)).toBe('https://schema.org/InStock')
  await look()

  // A version out of stock stays a choice, and says why.
  await green.click()
  await expect(page).toHaveURL(new RegExp(`${address}\\?spec=colour%3AGreen$`))
  await expect(main.getByRole('status').filter({ hasText: '₹' })).toContainText('₹10,499')
  await expect(stock).toHaveText('Out of stock')
  await expect(green).toHaveAttribute('aria-current', 'true')
  await look()

  // Sold out, or lost: the very next visit says so.
  await postOnce(admin, `${STOCK}/${black}/adjustments`, { change: -2, cause: 'LOST' })
  await page.goto(address)
  await expect(stock).toHaveText('Out of stock')
  expect(await availabilityFor(page)).toBe('https://schema.org/OutOfStock')
  await admin.close()
})
