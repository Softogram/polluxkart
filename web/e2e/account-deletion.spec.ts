import { SHOP_NAME } from '@/lib/shop'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { PASSWORD, becomeShopper, post, postOnce, signInElsewhere } from './shopper'

const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/

// Signing in to an account that is gone is refused, and the browser writes that down.
test.use({ expectedErrors: [/status of 401/] })

/** The rows B1 and B2 of docs/design/test/issue-167-account-deletion.md. */
test('a shopper deletes their account, is signed out everywhere, and cannot sign in again', async ({
  page,
  browser,
  look,
}) => {
  const email = await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    name: 'Priya Sharma',
    phone: '9876543210',
    line1: 'Flat 4B, Lotus Apartments',
    city: 'Pune',
    state: 'MAHARASHTRA',
    pincode: '411045',
  })
  const other = await signInElsewhere(browser, email)

  await page.goto('/account')
  await page.getByRole('main').getByRole('link', { name: 'Delete your account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Delete your account')
  await expect(page.getByText('This is about the account of')).toContainText(email)
  await look()

  // Without a password nothing is asked, and after going back nothing has happened.
  const button = page.getByRole('button', { name: 'Delete my account' })
  await button.click()
  await expect(page.getByText('Please fill this in.')).toBeVisible()
  const password = page.getByLabel('Your password', { exact: true })
  await password.fill(PASSWORD)
  await button.click()
  const question = page.getByRole('alertdialog', { name: 'Delete your account for good?' })
  await expect(question).toContainText(email)
  await look()
  await question.getByRole('button', { name: 'Go back' }).click()
  await expect(question).toBeHidden()
  await other.reload()
  await expect(other.getByText(email)).toBeVisible()

  await password.press('Enter')
  await question.getByRole('button', { name: 'Yes, delete it' }).click()

  await expect(page).toHaveURL(/\/account\/deleted$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account is deleted')
  await expect(page.getByRole('banner').getByRole('link', { name: 'Sign in' })).toBeVisible()
  await look()

  // The other device is signed out too.
  await other.reload()
  await expect(other).toHaveURL(/\/login\?next=%2Faccount$/)
  await other.close()

  await page.goto('/account')
  await page.getByLabel('Email address').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')
  await expect(
    page.getByText('This email address and this password do not belong together.'),
  ).toBeVisible()

  // The registration's email, then the one that says that it is done.
  const [last] = await emailsTo(email, 2)
  expect(last!.Subject).toContain('deleted')
  expect(last!.Subject).toContain(SHOP_NAME)
  expect(last!.Text).toContain('8 years')
})

test('an order that is not finished stands in the way, and stays with the shop afterwards', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // Changes nothing when the pincodes are in the shop already.
  importSample()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    await onlyEverywhereElse(admin, {
      rule: 'IN_DAYS',
      fewestDays: 2,
      mostDays: 4,
      cashOnDelivery: true,
    })
    const own = ownLetters()
    const charger = await sell(admin, {
      name: `Charger ${own}`,
      modelNumber: `CN-${own}`,
      category: `Chargers ${own}`,
      brand: `Zorvex ${own}`,
      pricePaise: 99_900,
    })
    const read = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
    const sku = ((await read.json()) as { skus: { id: string }[] }).skus[0]!.id
    await postOnce(admin, `/api/v1/admin/inventory/stock/${sku}/receipts`, { quantity: 1 })

    await becomeShopper(page)
    await post(page, '/api/v1/me/addresses', {
      ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
      ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
    })
    await post(page, '/api/v1/cart/items', { sku, quantity: 1 })
    await page.goto('/checkout')
    const main = page.getByRole('main')
    await main.getByRole('radio', { name: /Cash on Delivery/ }).check()
    await main
      .getByRole('region', { name: 'What it costs' })
      .getByRole('button', { name: 'Place order' })
      .click()
    await expect(page).toHaveURL(/\/confirmation$/)
    const number = NUMBER.exec(page.url())![0]

    await page.goto('/account/delete')
    await expect(main.getByRole('heading', { name: 'Finish these orders first' })).toBeVisible()
    await expect(main.getByRole('listitem').filter({ hasText: number })).toContainText(
      'is not delivered yet',
    )
    await expect(main.getByRole('button', { name: 'Delete my account' })).toHaveCount(0)
    await look()
    await main.getByRole('link', { name: `Order ${number}` }).click()
    await main.getByRole('button', { name: 'Cancel order' }).click()
    await page.getByRole('button', { name: 'Cancel the order' }).click()
    await expect(main.getByText('Your order is cancelled.')).toBeVisible()
    // The page is built again after a cancel. Leaving before that breaks it off, and WebKit writes "Load failed" (#120).
    await expect(main.getByRole('button', { name: 'Cancel order' })).toHaveCount(0)

    await page.goto('/account/delete')
    await main.getByLabel('Your password', { exact: true }).fill(PASSWORD)
    await main.getByRole('button', { name: 'Delete my account' }).click()
    await page.getByRole('button', { name: 'Yes, delete it' }).click()
    await expect(page).toHaveURL(/\/account\/deleted$/)

    // The shop still has the order with what it was sent to, and knows no account behind it.
    await admin.goto(`/admin/orders/${number}`)
    await expect(admin.getByRole('main')).toContainText('An account that was deleted')
    await expect(admin.getByRole('main')).toContainText('Priya Sharma')
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})
