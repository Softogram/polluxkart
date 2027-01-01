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
  // Added in the box above the list, which stays for the next one.
  const box = page.getByRole('region', { name: 'Add a brand' })
  await box.getByLabel('Name').fill(name)
  await page.keyboard.press('Enter')
  await expect(box.getByRole('status')).toHaveText(`${name} is added.`)
  await expect(box.getByLabel('Name')).toHaveValue('')
  await expect(page.getByRole('link', { name: `Rename ${name}` })).toBeVisible()
  await look()

  await page.getByRole('link', { name: `Rename ${name}` }).click()
  await expect(title).toHaveText(name)
  await look()
  await page.getByLabel('Name', { exact: true }).fill(`${name} India`)
  await page.keyboard.press('Enter')

  await expect(title).toHaveText('Brands')
  await page.getByRole('button', { name: `Delete ${name} India` }).click()
  await look()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Delete the brand' }).click()
  await expect(
    page.getByRole('status').filter({ hasText: `${name} India is deleted.` }),
  ).toBeVisible()
  await expect(page.getByRole('button', { name: `Delete ${name} India` })).toHaveCount(0)
})
