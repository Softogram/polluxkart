import { emailsTo, pageIn, newAddress } from './inbox'
import { expect, test } from './shop'

const PASSWORD = 'monsoon over Pune'

test('a shopper creates an account with the link in our email', async ({ page, look }) => {
  const address = newAddress()
  await page.goto('/register')
  await page.getByLabel('Email address').fill(address)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Look into your inbox')
  await look()

  const [email] = await emailsTo(address)
  await page.goto(pageIn(email!))
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')

  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account is ready')
  await look()

  // The same form again, with an address that has an account now: only the email tells.
  await page.goto('/register')
  await page.getByLabel('Email address').fill(address)
  await page.getByLabel('Password', { exact: true }).fill('somebody else')
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Look into your inbox')
  const [second] = await emailsTo(address, 2)
  expect(second!.Subject).toBe('You already have a PolluxKart account')
})

test.describe('a form with mistakes', () => {
  test.use({ expectedErrors: [/status of 400/] })

  test('says what is wrong at the field, with the keyboard alone', async ({ page, look }) => {
    await page.goto('/register')
    await page.getByLabel('Email address').focus()
    await page.keyboard.type('priya@example')
    await page.keyboard.press('Enter')

    await expect(page.getByLabel('Password', { exact: true })).toBeFocused()
    await expect(page.getByText('Please fill this in.')).toBeVisible()
    await look()

    await page.keyboard.type(PASSWORD)
    await page.keyboard.press('Enter')
    // Only the API finds this one: for a browser, an address needs no dot.
    await expect(page.getByLabel('Email address')).toBeFocused()
    await expect(page.getByText('This does not look right. Please check it.')).toBeVisible()
  })
})
