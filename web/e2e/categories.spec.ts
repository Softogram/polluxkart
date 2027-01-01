import { randomUUID } from 'node:crypto'
import { openArea } from './admin-frame'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'

test('an admin arranges a category and its specifications', async ({ page, look }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const title = page.getByRole('heading', { level: 1 })
  // The table on a laptop, a card for each on a phone: each has one link "Change" that shows.
  const list = page.getByRole('region', { name: 'Specifications', exact: true })
  const specifications = list.getByRole('link', { name: /^Change / })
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
  await expect(page.getByText('0 products on sale. At the top, with nothing inside.')).toBeVisible()
  const tax = page.getByRole('region', { name: 'Name and tax' })
  await expect(tax.getByLabel('HSN code')).toHaveValue('851713')
  await expect(tax.getByLabel('GST rate in percent')).toHaveValue('18')
  await expect(page.getByText('No specification yet')).toBeVisible()
  await look()

  await page.getByRole('link', { name: 'Add a specification' }).click()
  await expect(title).toHaveText('Add a specification')
  await page.getByLabel('Name').fill('Colour')
  await page.getByLabel('Heading').fill('Body')
  await page.getByLabel('The list').fill('Midnight black\nBlue\n')
  await page.getByLabel('Choose a version by it').check()
  const seen = page.getByRole('region', { name: 'What shoppers will see' })
  await expect(seen).toContainText('Colour, under Body: one of Midnight black, Blue.')
  await look()
  await page.getByRole('button', { name: 'Add the specification' }).click()
  await expect(specifications).toHaveCount(1)
  await expect(list).toContainText('Midnight black, Blue')

  await page.getByRole('link', { name: 'Add a specification' }).click()
  await page.getByLabel('A number, such as 6.1 inches').check()
  await page.getByLabel('Name').fill('Display size')
  await page.getByLabel('Heading').fill('Display')
  await page.getByLabel('Unit').fill('inches')
  await page.keyboard.press('Enter')
  await expect(specifications).toHaveCount(2)
  await look()

  await page.getByRole('button', { name: 'Move up Display size' }).click()
  await expect(specifications.first()).toHaveAccessibleName('Change Display size')

  await page.getByRole('link', { name: 'Change Colour' }).click()
  await expect(title).toHaveText('Change Colour')
  await expect(page.getByLabel('One of a list, such as a colour')).toBeDisabled()
  await look()
  await page.getByLabel('Name').fill('Finish')
  await page.keyboard.press('Enter')
  await expect(specifications.nth(1)).toHaveAccessibleName('Change Finish')

  // Deleted on its own page, after a question.
  await specifications.nth(1).click()
  await page.getByRole('button', { name: 'Delete the specification' }).click()
  await look()
  await page
    .getByRole('alertdialog')
    .getByRole('button', { name: 'Delete the specification' })
    .click()
  await expect(title).toHaveText(name)
  await expect(specifications).toHaveCount(1)

  await page.getByRole('button', { name: 'Delete the category' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Delete the category' }).click()
  await expect(title).toHaveText('Categories')
  await expect(page.getByRole('link', { name })).toHaveCount(0)
})
