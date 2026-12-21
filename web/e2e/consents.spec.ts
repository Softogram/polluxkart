import { emailsTo, newAddress, pageIn } from './inbox'
import type { Page } from '@playwright/test'
import { expect, test } from './shop'
import { PASSWORD } from './shopper'

/** The day in India, as the account page writes it. */
const today = () =>
  new Intl.DateTimeFormat('en-IN', {
    timeZone: 'Asia/Kolkata',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  }).format(new Date())

async function makeAnAccount(page: Page, tick: boolean) {
  const address = newAddress()
  await page.goto('/register')
  const offers = page.getByRole('checkbox', { name: 'Send me offers and news by email' })
  await expect(offers).not.toBeChecked()
  for (const box of await page.getByRole('checkbox').all()) await expect(box).not.toBeChecked()
  await page.getByLabel('Email address').fill(address)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  if (tick) await offers.check()
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Look into your inbox')

  const [email] = await emailsTo(address)
  await page.goto(pageIn(email!))
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account is ready')
}

const choices = (page: Page) => page.getByRole('region', { name: 'Your choices' })

test('a shopper agrees to the terms, asks for offers and stops them with one press each', async ({
  page,
  look,
}) => {
  await page.goto('/register')
  const sentence = page.getByText(/By creating an account/)
  await expect(sentence).toHaveText(
    'By creating an account, you agree to our Terms and conditions and our Privacy policy.',
  )
  await expect(sentence.getByRole('link', { name: 'Terms and conditions' })).toHaveAttribute(
    'href',
    '/terms',
  )
  await expect(sentence.getByRole('link', { name: 'Privacy policy' })).toHaveAttribute(
    'href',
    '/privacy',
  )
  await look()

  await makeAnAccount(page, false)
  await page.goto('/account')
  await expect(choices(page)).toContainText('You have not asked for offers and news by email.')
  await expect(choices(page)).toContainText(
    `You agreed to our Terms and conditions and our Privacy policy on ${today()}.`,
  )
  await look()

  await choices(page).getByRole('button', { name: 'Send me offers and news by email' }).click()
  await expect(choices(page)).toContainText(`You asked for offers and news by email on ${today()}.`)
  await expect(choices(page).getByRole('status')).toHaveText('Saved.')
  await look()
  await page.reload()
  await expect(choices(page)).toContainText(`You asked for offers and news by email on ${today()}.`)

  await choices(page).getByRole('button', { name: 'Stop offers and news by email' }).click()
  await expect(choices(page)).toContainText('You have not asked for offers and news by email.')
  await page.reload()
  await expect(
    choices(page).getByRole('button', { name: 'Send me offers and news by email' }),
  ).toBeVisible()
})

test('a shopper who ticked the box has asked for offers from the start', async ({ page }) => {
  await makeAnAccount(page, true)

  await page.goto('/account')
  await expect(choices(page)).toContainText(`You asked for offers and news by email on ${today()}.`)
})

test('a shopper who signs up with Google reads what that means, and asks for nothing yet', async ({
  page,
  look,
}) => {
  const address = newAddress()
  await page.goto('/login?next=/account')
  const google = page.getByRole('link', { name: 'Continue with Google' })
  await expect(page.getByText(/By continuing with Google/)).toHaveText(
    'By continuing with Google, you agree to our Terms and conditions and our Privacy policy.',
  )
  await look()

  await google.click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Not the real Google')
  await page.getByLabel('Email address').fill(address)
  await page.getByRole('button', { name: 'Sign in' }).click()

  await expect(page).toHaveURL('/account')
  await expect(choices(page)).toContainText('You have not asked for offers and news by email.')
  await expect(choices(page)).toContainText(
    `You agreed to our Terms and conditions and our Privacy policy on ${today()}.`,
  )
})
