import { expect, test } from './shop'
import { becomeShopper } from './shopper'

test.describe('the address book', () => {
  // The API refuses the first pincode.
  test.use({ expectedErrors: [/status of 400/] })

  test('keeps where a shopper wants their orders', async ({ page, look }) => {
    const title = page.getByRole('heading', { level: 1 })
    const addresses = page.getByRole('main').getByRole('listitem')
    await becomeShopper(page)

    await page.goto('/account')
    await page.getByLabel('Your name').fill('Priya')
    await page.getByRole('button', { name: 'Save your name' }).click()
    await expect(page.getByText('Saved.')).toBeVisible()
    await look()
    await page.getByRole('main').getByRole('link', { name: 'Your addresses' }).click()
    await expect(title).toHaveText('Your addresses')
    await look()

    await page.getByRole('link', { name: 'Add an address' }).click()
    await expect(title).toHaveText('Add an address')
    await page.getByLabel('Full name').fill('Priya Sharma')
    await page.getByLabel('Mobile number').fill('+91 98765 43210')
    await page.getByLabel('Flat, house number, building').fill('Flat 4B, Lotus Apartments')
    await page.getByLabel('Town or city').fill('Pune')
    await page.getByLabel('State').selectOption('Maharashtra')
    await page.getByLabel('Pincode').fill('011045')
    await page.keyboard.press('Enter')
    await expect(page.getByText('This does not look right. Please check it.')).toBeVisible()
    await expect(page.getByLabel('Pincode')).toBeFocused()
    await look()
    await page.getByLabel('Pincode').fill('411 045')
    await page.keyboard.press('Enter')

    await expect(title).toHaveText('Your addresses')
    await expect(addresses).toHaveCount(1)
    await expect(addresses).toContainText('Pune 411045')
    await expect(addresses).toContainText('98765 43210')

    await page.getByRole('link', { name: 'Add an address' }).click()
    await page.getByLabel('Full name').fill('Rahul Sharma')
    await page.getByLabel('Mobile number').fill('9123456780')
    await page.getByLabel('Flat, house number, building').fill('12 MG Road')
    await page.getByLabel('Pincode').fill('560001')
    await page.getByLabel('Town or city').fill('Bangalore')
    await page.getByLabel('State').selectOption('Karnataka')
    await page.getByRole('button', { name: 'Save the address' }).click()
    await expect(addresses).toHaveCount(2)
    await look()

    await page.getByRole('link', { name: 'Change Rahul Sharma, 12 MG Road' }).click()
    await expect(title).toHaveText('Change an address')
    await page.getByLabel('Town or city').fill('Bengaluru')
    await page.keyboard.press('Enter')
    await expect(addresses.nth(1)).toContainText('Bengaluru 560001')

    await page.getByRole('button', { name: 'Make default Rahul Sharma, 12 MG Road' }).click()
    await expect(addresses.first()).toContainText('Rahul Sharma')
    await expect(addresses.first()).toContainText('Default')

    await page.getByRole('button', { name: 'Delete Rahul Sharma, 12 MG Road' }).click()
    await look()
    await page.getByRole('button', { name: 'Delete the address' }).click()
    await expect(page.getByText('The address is deleted.')).toBeVisible()
    await expect(addresses).toHaveCount(1)
    await expect(addresses).toContainText('Priya Sharma')
    await expect(addresses).toContainText('Default')
  })
})
