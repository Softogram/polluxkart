import { randomUUID } from 'node:crypto'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'

test('an admin adds, renames and deletes a brand', async ({ page, look }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const title = page.getByRole('heading', { level: 1 })
  // The shop keeps its brands between two runs.
  const name = `Acme ${randomUUID().slice(0, 8)}`
  await becomeAdmin(page)

  await page.goto('/admin/brands')
  await expect(title).toHaveText('Brands')
  await look()
  await page.getByRole('link', { name: 'Add a brand' }).click()
  await expect(title).toHaveText('Add a brand')
  await look()
  await page.getByLabel('Name').fill(name)
  await page.keyboard.press('Enter')

  await page.getByRole('link', { name }).click()
  await expect(title).toHaveText(name)
  await look()
  await page.getByLabel('Name').fill(`${name} India`)
  await page.keyboard.press('Enter')

  await page.getByRole('link', { name: `${name} India` }).click()
  await page.getByRole('button', { name: 'Delete the brand' }).click()
  await look()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Delete the brand' }).click()
  await expect(title).toHaveText('Brands')
  await expect(page.getByRole('link', { name })).toHaveCount(0)
})
