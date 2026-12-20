import { becomeAdmin } from './authenticator'
import { isBesideThePage, openFilters } from './filters'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { put } from './shopper'

test('a brand has a page, with a filter by category and by country', async ({
  page,
  browser,
  look,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const phones = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  const watches = { id: await add(admin, 'categories', { name: `Watches ${own}` }) }
  const zorvex = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  for (const [name, category, brand, countryOfOrigin] of [
    ['Pocket 5', phones, zorvex, 'IN'],
    ['Pocket 6', phones, zorvex, 'CN'],
    ['Round 1', watches, zorvex, 'CN'],
    ['Other 1', watches, `Quilpo ${own}`, 'CN'],
  ] as const) {
    const modelNumber = `${name}-${own}`
    await sell(admin, { name, modelNumber, category, brand, countryOfOrigin, pricePaise: 999_900 })
  }
  const products = page.getByRole('article')
  const form = page.getByRole('form', { name: 'Filter and sort' })

  await page.goto(`/brands/zorvex-${own}`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Zorvex ${own}`)
  await expect(products).toHaveCount(3)
  await look()

  await openFilters(page)
  await form.getByText(`Phones ${own} (2)`).click()
  await form.getByText('Country of origin', { exact: true }).click()
  await form.getByText('China (2)').click()
  await look()
  await form.getByRole('button', { name: 'Show one result' }).click()
  await expect(products).toHaveCount(1)
  await expect(products).toContainText('Pocket 6')
  await expect(page).toHaveURL(`/brands/zorvex-${own}?category=phones-${own}&country=CN`)
  if (!isBesideThePage(page)) await expect(form).toBeHidden()

  // The page without filters is kept, and shows the names of categories too.
  const address = `/api/v1/admin/catalog/categories/${phones.id}?version=0`
  await put(admin, address, { name: `Mobiles ${own}` })
  await admin.close()
  const names = page.locator('form', { hasText: 'Country of origin' }) // On a phone it is in its panel.
  await expect(async () => {
    await page.goto(`/brands/zorvex-${own}`)
    expect(await names.textContent()).toContain(`Mobiles ${own} (2)`)
  }).toPass()
})
