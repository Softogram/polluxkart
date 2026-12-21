import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { newAddress } from './inbox'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD, post, postOnce } from './shopper'

const ITEMS = '/api/v1/cart/items'
const COOKIE = '__Host-pk_cart'
const ADDED = 'This was also in your cart from before you signed in, so we added the two together.'

/** Two products on sale with stock, each with one version. Returns their names and the ids of their versions. */
async function twoProducts(admin: Page) {
  const own = ownLetters()
  const category = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  const brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  const sold = []
  for (const [name, pricePaise] of [
    [`Pocket ${own}`, 999_900],
    [`Sleeve ${own}`, 99_900],
  ] as const) {
    const { id } = await sell(admin, {
      name,
      modelNumber: `${name.slice(0, 2)}-${own}`,
      category,
      brand,
      pricePaise,
    })
    const product = await admin.request.get(`/api/v1/admin/catalog/products/${id}`)
    const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
    await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
    sold.push({ name, sku: sku!.id })
  }
  return sold as [{ name: string; sku: string }, { name: string; sku: string }]
}

/** The cookie of a guest cart in this browser, if it has one. */
const guestCookie = async (page: Page) =>
  (await page.context().cookies()).find(({ name }) => name === COOKIE)?.value

test('a guest cart joins the cart of the account when the shopper signs in', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const [pocket, sleeve] = await twoProducts(admin)
  await admin.close()
  const lines = page.getByRole('main').getByRole('listitem')

  // The account already holds one, put there on another device.
  const device = await browser.newPage()
  const email = await becomeShopper(device)
  await post(device, ITEMS, { sku: pocket.sku, quantity: 1 })
  await device.goto('/cart')
  await expect(device.getByRole('main').getByRole('listitem')).toHaveCount(1)

  // Here, as a guest, the same one and another.
  await post(page, ITEMS, { sku: pocket.sku, quantity: 1 })
  await post(page, ITEMS, { sku: sleeve.sku, quantity: 1 })
  await page.goto('/cart')
  await expect(lines).toHaveCount(2)
  expect(await guestCookie(page)).toBeDefined()

  await page.getByRole('banner').getByRole('link', { name: 'Sign in' }).click()
  await page.getByLabel('Email address').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')

  await expect(page).toHaveURL('/cart')
  await expect(lines).toHaveCount(2)
  const pocketLine = lines.filter({ hasText: pocket.name })
  await expect(pocketLine.getByRole('group')).toContainText('2')
  await expect(pocketLine).toContainText(ADDED)
  await expect(lines.filter({ hasText: sleeve.name })).not.toContainText('before you signed in')
  await expect(page.getByRole('region', { name: 'Summary' })).toContainText('Subtotal (3 items)')
  // The header asks for the cart once more, and its answer makes the browser forget the guest cart.
  await expect.poll(() => guestCookie(page)).toBeUndefined()
  await look()

  // The same cart on the other device.
  await device.reload()
  const there = device.getByRole('main').getByRole('listitem')
  await expect(there).toHaveCount(2)
  await expect(there.filter({ hasText: pocket.name }).getByRole('group')).toContainText('2')
  await device.close()

  // The account's cart stays with the account, and not in this browser.
  await page.goto('/account')
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL('/')
  await page.goto('/cart')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your cart is empty')
  await look()
})

test('a guest cart joins a new account made with Google', async ({ page, look, browser }) => {
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const [pocket] = await twoProducts(admin)
  await admin.close()
  await post(page, ITEMS, { sku: pocket.sku, quantity: 3 })

  await page.goto('/login?next=/cart')
  await page.getByRole('link', { name: 'Continue with Google' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Not the real Google')
  await page.getByLabel('Email address').fill(newAddress())
  await page.getByRole('button', { name: 'Sign in' }).click()

  await expect(page).toHaveURL('/cart')
  const lines = page.getByRole('main').getByRole('listitem')
  await expect(lines).toHaveCount(1)
  await expect(lines.getByRole('group')).toContainText('3')
  await expect(lines).not.toContainText('before you signed in')
  await expect(page.getByRole('banner').getByRole('link', { name: /^Account/ })).toBeVisible()
  await expect.poll(() => guestCookie(page)).toBeUndefined()
  await look()
})
