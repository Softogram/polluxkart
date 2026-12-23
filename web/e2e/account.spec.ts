import { SHOP_NAME } from '@/lib/shop'
import { emailsTo, pageIn, newAddress } from './inbox'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD, signInElsewhere } from './shopper'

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
  await page.goto('/account')
  await expect(page.getByText(`You are signed in as ${address}.`)).toBeVisible()

  // The same form again, with an address that has an account now: only the email tells.
  await page.goto('/register')
  await page.getByLabel('Email address').fill(address)
  await page.getByLabel('Password', { exact: true }).fill('somebody else')
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Look into your inbox')
  const [second] = await emailsTo(address, 2)
  expect(second!.Subject).toBe(`You already have a ${SHOP_NAME} account`)
})

test('a shopper signs in with Google, and has no password', async ({ page, look }) => {
  const title = page.getByRole('heading', { level: 1 })
  const address = newAddress()
  const signInAtGoogle = async () => {
    await page.getByRole('link', { name: 'Continue with Google' }).click()
    await expect(title).toHaveText('Not the real Google')
    await page.getByLabel('Email address').fill(address)
    await page.getByRole('button', { name: 'Sign in' }).click()
  }

  await page.goto('/login?next=/account')
  await signInAtGoogle()
  await expect(page).toHaveURL('/account')
  await expect(page.getByText(address)).toBeVisible()
  await page.getByRole('link', { name: 'Your password and your devices' }).click()
  await expect(page.getByRole('heading', { name: 'You sign in with Google' })).toBeVisible()
  await look()

  await page.goto('/account')
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL('/')
  await page.goto('/register')
  await signInAtGoogle()
  await expect(page).toHaveURL('/')
  await page.goto('/account')
  await expect(page.getByText(address)).toBeVisible()
})

test('a shopper reads why Google could not sign them in', async ({ page }) => {
  await page.goto('/login?next=/account')
  await page.getByRole('link', { name: 'Continue with Google' }).click()
  await page.getByLabel('Email address').fill(newAddress())
  await page.getByLabel('Google has confirmed it').uncheck()
  await page.getByRole('button', { name: 'Sign in' }).click()

  await expect(page.getByRole('main').getByRole('alert')).toContainText(
    'Google has not confirmed your email address yet',
  )
  await expect(page).toHaveURL('/login?next=%2Faccount&problem=google_email_unconfirmed')
})

test.describe('a shopper with an account', () => {
  test.use({ expectedErrors: [/status of 40[01]/] })

  test('signs out and in again, and ends where they wanted to go', async ({ page, look }) => {
    const title = page.getByRole('heading', { level: 1 })
    const address = await becomeShopper(page)
    await page.goto('/account')
    await expect(page.getByText(address)).toBeVisible()
    await look()

    // To another page and back, so that the browser's history holds the account twice.
    await page.goto('/about')
    await page.goto('/account')
    await page.getByRole('button', { name: 'Sign out' }).click()
    await expect(page).toHaveURL('/')

    // The next person at this computer presses the back button.
    await page.goBack()
    await expect(title).toHaveText(`About ${SHOP_NAME}`)
    await page.goBack()
    await expect(title).toHaveText('Sign in')
    await expect(page.getByText(address)).toHaveCount(0)

    await page.getByLabel('Email address').fill(address)
    await page.getByLabel('Password', { exact: true }).fill('monsoon over Mumbai')
    await page.keyboard.press('Enter')
    await expect(page.getByRole('main').getByRole('alert')).toContainText('do not belong together')
    await look()

    await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
    await page.keyboard.press('Enter')
    await expect(page).toHaveURL('/account')
    await expect(page.getByText(address)).toBeVisible()
  })

  test('forgot their password, and chooses a new one', async ({ page, browser, look }) => {
    const title = page.getByRole('heading', { level: 1 })
    const address = await becomeShopper(await browser.newPage())
    // Somebody who knows the old password is signed in elsewhere.
    const stranger = await signInElsewhere(browser, address)

    await page.goto('/login')
    await page.getByRole('link', { name: 'Forgot your password?' }).click()
    await expect(title).toHaveText('Forgot your password?')
    await page.getByLabel('Email address').fill(address)
    await page.keyboard.press('Enter')
    await expect(title).toHaveText('Look into your inbox')
    await look()

    const [email] = await emailsTo(address, 2)
    await page.goto(pageIn(email!))
    await page.getByLabel('New password').fill('monsoon over Mumbai')
    await page.keyboard.press('Enter')
    await expect(title).toHaveText('Your password is changed')
    await look()

    await stranger.reload()
    await expect(stranger.getByRole('heading', { level: 1 })).toHaveText('Sign in')
    await stranger.close()

    await page.getByRole('main').getByRole('link', { name: 'Sign in' }).click()
    await page.getByLabel('Email address').fill(address)
    await page.getByLabel('Password', { exact: true }).fill('monsoon over Mumbai')
    await page.keyboard.press('Enter')
    await expect(page).toHaveURL('/')
    await page.goto('/account')
    await expect(page.getByText(address)).toBeVisible()
    const [changed] = await emailsTo(address, 3)
    expect(changed!.Subject).toBe(`Your ${SHOP_NAME} password was changed`)
  })

  test('signs out a phone that they lost', async ({ page, browser, look }) => {
    const address = await becomeShopper(page)
    const phone = await signInElsewhere(browser, address)

    await page.goto('/account')
    await page.getByRole('link', { name: 'Your password and your devices' }).click()
    await expect(page.getByRole('main').getByRole('listitem')).toHaveCount(2)
    await expect(page.getByRole('main').getByRole('listitem').first()).toContainText('This device')
    await look()

    await page.getByRole('button', { name: 'Sign out everywhere else' }).click()
    await expect(page.getByText('All other devices are signed out.')).toBeVisible()
    await expect(page.getByRole('main').getByRole('listitem')).toHaveCount(1)

    await phone.reload()
    await expect(phone.getByRole('heading', { level: 1 })).toHaveText('Sign in')
    await phone.close()
  })

  test('changes their password', async ({ page, browser, look }) => {
    const address = await becomeShopper(page)
    const phone = await signInElsewhere(browser, address)
    await page.goto('/account/security')
    await expect(page.getByRole('main').getByRole('listitem')).toHaveCount(2)
    await page.getByLabel('Current password').fill('monsoon over Delhi')
    await page.getByLabel('New password').fill('monsoon over Mumbai')
    await page.keyboard.press('Enter')
    await expect(page.getByText('This is not your current password.')).toBeVisible()
    await expect(page.getByLabel('Current password')).toBeFocused()
    await look()

    await page.getByLabel('Current password').fill(PASSWORD)
    await page.keyboard.press('Enter')
    await expect(page.getByText('Your password is changed.')).toBeVisible()
    await expect(page.getByRole('main').getByRole('listitem')).toHaveCount(1)
    await phone.reload()
    await expect(phone.getByRole('heading', { level: 1 })).toHaveText('Sign in')
    await phone.close()
    await page.goto('/account')
    await expect(page.getByText(address)).toBeVisible()

    await page.getByRole('button', { name: 'Sign out' }).click()
    await expect(page).toHaveURL('/')
    await page.goto('/login?next=/account')
    await page.getByLabel('Email address').fill(address)
    await page.getByLabel('Password', { exact: true }).fill('monsoon over Mumbai')
    await page.keyboard.press('Enter')
    await expect(page.getByText(address)).toBeVisible()
  })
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
