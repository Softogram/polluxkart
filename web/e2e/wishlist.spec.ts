import { becomeAdmin } from './authenticator'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD, postOnce } from './shopper'

test('a shopper saves a product from its page, signs in on the way, and moves it to the cart later', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const name = `Pocket ${own}`
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  const brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  const { id } = await sell(admin, {
    name,
    modelNumber: `PK-${own}`,
    category,
    brand,
    pricePaise: 999_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
  await admin.close()
  // The account is made on another device, and this browser is a stranger.
  const device = await browser.newPage()
  const email = await becomeShopper(device)
  await device.close()

  await page.goto(`/c/phones-${own}`)
  await page.getByRole('main').getByRole('link', { name }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name)
  const address = new URL(page.url()).pathname
  await page.getByRole('button', { name: `Add ${name} to your wishlist` }).click()

  // To sign in, and back to the same page with the product saved.
  await expect(page).toHaveURL(`/login?next=${encodeURIComponent(address)}`)
  await page.getByLabel('Email address').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL(address)
  const heart = page.getByRole('button', { name: `Remove ${name} from your wishlist` })
  await expect(heart).toBeVisible()
  await expect(page.getByRole('main')).toContainText('Saved to your wishlist.')
  await look()

  // The card in the list knows it too.
  await page.goto(`/c/phones-${own}`)
  await expect(
    page.getByRole('main').getByRole('button', { name: `Remove ${name} from your wishlist` }),
  ).toBeVisible()
  await look()

  await page.goto('/account')
  await page.getByRole('main').getByRole('link', { name: 'Your wishlist' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your wishlist')
  const wish = page.getByRole('main').getByRole('listitem')
  await expect(wish).toHaveCount(1)
  await expect(wish).toContainText(name)
  await expect(wish).toContainText('₹9,999')
  await look()

  await wish.getByRole('button', { name: `Move to cart ${name}` }).click()
  await expect(page.getByRole('main')).toContainText(`${name} is in your cart now.`)
  await expect(page.getByRole('heading', { name: 'Your wishlist is empty' })).toBeVisible()
  await look()
  await page.goto('/cart')
  await expect(page.getByRole('main').getByRole('listitem')).toContainText(name)
})

test('a heart on a card saves and takes out again, and the page of the wishlist follows', async ({
  page,
  look,
  browser,
}) => {
  test.slow()
  const own = ownLetters()
  const name = `Sleeve ${own}`
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = { id: await add(admin, 'categories', { name: `Covers ${own}` }) }
  const brand = { id: await add(admin, 'brands', { name: `Quilpo ${own}` }) }
  await sell(admin, { name, modelNumber: `SL-${own}`, category, brand, pricePaise: 99_900 })
  await admin.close()
  await becomeShopper(page)

  await page.goto(`/c/covers-${own}`)
  const main = page.getByRole('main')
  await main.getByRole('button', { name: `Add ${name} to your wishlist` }).click()
  await expect(
    main.getByRole('button', { name: `Remove ${name} from your wishlist` }),
  ).toBeVisible()
  await look()

  await page.goto('/account/wishlist')
  await expect(main.getByRole('listitem')).toContainText(name)
  await page.goBack()
  await main.getByRole('button', { name: `Remove ${name} from your wishlist` }).click()
  await expect(main.getByRole('button', { name: `Add ${name} to your wishlist` })).toBeVisible()

  await page.goto('/account/wishlist')
  await expect(page.getByRole('heading', { name: 'Your wishlist is empty' })).toBeVisible()
  await look()
})
