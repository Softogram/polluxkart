import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { postOnce } from './shopper'

const STOCK = '/api/v1/admin/inventory/stock'

/** The id of the one version of a product. */
async function onlyVersionOf(admin: Page, product: string): Promise<string> {
  const answer = await admin.request.get(`/api/v1/admin/catalog/products/${product}`)
  const { skus } = (await answer.json()) as { skus: { id: string }[] }
  return skus[0]!.id
}

test('the cart says when a price changed and what cannot be ordered, and "OK" keeps the new price', async ({
  page,
  look,
  browser,
  browserName,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = { id: await add(admin, 'categories', { name: `Tablets ${own}` }) }
  const brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  const pocket = await sell(admin, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category,
    brand,
    pricePaise: 999_900,
  })
  const sleeve = await sell(admin, {
    name: `Sleeve ${own}`,
    modelNumber: `SL-${own}`,
    category,
    brand,
    pricePaise: 99_900,
  })
  const sleeveVersion = await onlyVersionOf(admin, sleeve.id)
  await postOnce(admin, `${STOCK}/${await onlyVersionOf(admin, pocket.id)}/receipts`, {
    quantity: 2,
  })
  await postOnce(admin, `${STOCK}/${sleeveVersion}/receipts`, { quantity: 1 })
  const main = page.getByRole('main')
  const pocketLine = main.getByRole('listitem').filter({ hasText: `Pocket ${own}` })
  const sleeveLine = main.getByRole('listitem').filter({ hasText: `Sleeve ${own}` })
  const said = main.getByRole('status')

  // A guest puts both into the cart, at the prices that their pages show.
  for (const name of ['pocket', 'sleeve']) {
    await page.goto(`/p/zorvex-${own}-${name}-${own}`)
    await main.getByRole('button', { name: 'Add to cart' }).click()
    await expect(main.getByText('Added to your cart.')).toBeVisible()
  }
  await page.goto('/cart')
  await expect(main.getByRole('listitem')).toHaveCount(2)
  await expect(main).not.toContainText('since you chose')
  await expect(main).not.toContainText('stock')

  // An admin raises one price, and the last unit of the other goes missing.
  await pocket.changePrice(1_049_900)
  await postOnce(admin, `${STOCK}/${sleeveVersion}/adjustments`, { change: -1, cause: 'LOST' })
  await admin.close()

  await page.reload()
  await expect(main).toContainText(
    '2 things in your cart have changed since you chose them. Their lines say how.',
  )
  await expect(pocketLine).toContainText(
    'The price went up from ₹9,999 to ₹10,499 since you chose it.',
  )
  await expect(pocketLine).toContainText('₹10,499 each')
  await expect(sleeveLine).toContainText(
    'Out of stock just now. It cannot be ordered until it is back.',
  )
  // The subtotal follows today's prices, also of what is out of stock.
  await expect(main.getByRole('region', { name: 'Summary' })).toContainText('₹11,498')
  await look()

  // Only with the keyboard: "OK", and the keyboard stays on the line, at its price.
  const ok = pocketLine.getByRole('button', { name: `OK, keep Pocket ${own} at the new price` })
  await goByKeyboard(ok, browserName)
  await page.keyboard.press('Enter')
  await expect(said).toHaveText(`Pocket ${own} stays in your cart at ₹10,499 each.`)
  await expect(pocketLine).not.toContainText('The price went up')
  await expect(pocketLine.getByText('₹10,499 each')).toBeFocused()
  await expect(main).toContainText(
    '1 thing in your cart has changed since you chose it. Its line says how.',
  )
  await look()

  // The cart keeps it, for the next visit.
  await page.reload()
  await expect(pocketLine).toContainText('₹10,499 each')
  await expect(pocketLine).not.toContainText('The price went up')

  // More than the shop has: the line says so, and a screen reader hears it, but never how many there are.
  await pocketLine.getByRole('button', { name: `One more Pocket ${own}` }).click()
  await expect(pocketLine.getByRole('group')).toContainText('2')
  await expect(pocketLine).not.toContainText('in stock just now')
  await pocketLine.getByRole('button', { name: `One more Pocket ${own}` }).click()
  await expect(pocketLine).toContainText(
    'We do not have 3 of this in stock just now. Choose fewer, or remove it.',
  )
  await expect(said).toHaveText(
    `Pocket ${own}: 3 in your cart. Pocket ${own}: We do not have 3 of this in stock just now. Choose fewer, or remove it.`,
  )
  await look()

  await pocketLine.getByRole('button', { name: `One fewer Pocket ${own}` }).click()
  await expect(pocketLine.getByRole('group')).toContainText('2')
  await expect(pocketLine).not.toContainText('in stock just now')
})
