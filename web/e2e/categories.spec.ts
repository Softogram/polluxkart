import { randomUUID } from 'node:crypto'
import { openArea } from './admin-frame'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'

test('an admin arranges a category and its specifications', async ({ page, look }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const title = page.getByRole('heading', { level: 1 })
  const main = page.getByRole('main')
  const specifications = main.getByRole('listitem')
  // The shop keeps its categories between two runs.
  const name = `Phones ${randomUUID().slice(0, 8)}`
  await becomeAdmin(page)

  await page.goto('/admin')
  await look()
  await openArea(page, 'Categories')
  await expect(title).toHaveText('Categories')
  await look()

  // An address that was typed wrong, or cut off when somebody sent it on.
  expect((await page.request.get('/admin/categories/nothing')).status()).toBe(404)

  await page.getByRole('link', { name: 'Add a category' }).click()
  await expect(title).toHaveText('Add a category')
  await page.getByLabel('Name').fill(name)
  await page.getByLabel('HSN code').fill('8517 13')
  await page.getByLabel('GST rate in percent').fill('18')
  await look()
  await page.keyboard.press('Enter')

  await expect(title).toHaveText(name)
  await expect(page.getByLabel('HSN code')).toHaveValue('851713')
  await expect(page.getByLabel('GST rate in percent')).toHaveValue('18')
  await expect(page.getByText('No specification yet')).toBeVisible()
  await look()

  await page.getByRole('link', { name: 'Add a specification' }).click()
  await expect(title).toHaveText(`Add a specification to ${name}`)
  await page.getByLabel('Name').fill('Colour')
  await page.getByLabel('Heading').fill('Body')
  await page.getByLabel('The list').fill('Midnight black\nBlue\n')
  await page.getByLabel('Choose a version by it').check()
  await look()
  await page.getByRole('button', { name: 'Add the specification' }).click()
  await expect(specifications).toHaveCount(1)
  await expect(specifications).toContainText('Midnight black, Blue')

  await page.getByRole('link', { name: 'Add a specification' }).click()
  await page.getByLabel('What it is').selectOption('A number, such as 6.1 inches')
  await page.getByLabel('Name').fill('Display size')
  await page.getByLabel('Heading').fill('Display')
  await page.getByLabel('Unit').fill('inches')
  await page.keyboard.press('Enter')
  await expect(specifications).toHaveCount(2)
  await look()

  await page.getByRole('button', { name: 'Move up Display size' }).click()
  await expect(specifications.first()).toContainText('A number in inches')

  await page.getByRole('link', { name: 'Change Colour' }).click()
  await expect(title).toHaveText('Change Colour')
  await expect(page.getByLabel('What it is')).toBeDisabled()
  await look()
  await page.getByLabel('Name').fill('Finish')
  await page.keyboard.press('Enter')
  await expect(specifications.nth(1)).toContainText('Finish')

  await page.getByRole('button', { name: 'Delete Finish' }).click()
  await look()
  await page.getByRole('button', { name: 'Delete the specification' }).click()
  await expect(page.getByText('Finish is deleted.')).toBeVisible()
  await expect(specifications).toHaveCount(1)

  await page.getByRole('button', { name: 'Delete the category' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Delete the category' }).click()
  await expect(title).toHaveText('Categories')
  await expect(page.getByRole('link', { name })).toHaveCount(0)
})
