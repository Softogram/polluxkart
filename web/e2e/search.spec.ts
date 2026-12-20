import { becomeAdmin } from './authenticator'
import { openFilters } from './filters'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'

test('a shopper finds a product, also with a spelling mistake', async ({ page, look }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const category = `Phones ${own}`
  await becomeAdmin(page)
  await sell(page, {
    name: 'Pocket 5',
    modelNumber: `PK-${own}5X/IN`,
    category,
    brand: `Zorvex${own}`,
    pricePaise: 999_900,
  })
  await page.context().clearCookies()
  const title = page.getByRole('heading', { level: 1 })
  const product = page.getByRole('article').filter({ hasText: 'Pocket 5' })
  const search = async (text: string) => {
    await page.getByRole('searchbox').fill(text)
    await page.keyboard.press('Enter')
  }

  await page.goto('/search')
  await look()
  await search(`pk ${own}5x`)
  await expect(title).toHaveText(`Results for “pk ${own}5x”`)
  await expect(product).toContainText('₹9,999')
  await expect(product).toContainText('Origin: India')
  await expect(product.getByRole('img')).toBeVisible()
  await look()

  await search(`Zorvxe${own}`)
  await expect(title).toHaveText(`Results for “zorvex${own}”`)
  await expect(product).toBeVisible()
  await look()

  await openFilters(page)
  await page.getByLabel('Highest price in rupees').fill('9,000')
  await look()
  await page.getByRole('button', { name: 'Show 0 results' }).click()
  await expect(page.getByText('Nothing matches your filters')).toBeVisible()
  await expect(page).toHaveURL(/maxPrice=9%2C000/)
  await look()
  await page.getByRole('link', { name: 'Clear filters' }).click()
  await expect(product).toBeVisible()

  await search(`${own}${own}`)
  await expect(title).toHaveText(`Nothing found for “${own}${own}”`)
  await look()
  await page.getByRole('main').getByRole('link', { name: category }).click()
  await expect(title).toHaveText(category)
  await expect(product).toBeVisible()
})

test.describe('an address that does not exist', () => {
  test.use({ expectedErrors: [/status of 404/] })

  test('lets a shopper search', async ({ page }) => {
    await page.goto('/nothing-here')

    await page.getByRole('searchbox').fill('a phone that nobody sells')
    await page.getByRole('button', { name: 'Search' }).click()

    await expect(page).toHaveURL('/search?q=a+phone+that+nobody+sells')
    await expect(page.getByRole('heading', { level: 1 })).toContainText('a phone that nobody sells')
  })
})
