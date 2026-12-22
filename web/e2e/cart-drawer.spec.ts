import type { Locator, Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { postOnce } from './shopper'

/** The id of the one version of a product. */
async function onlyVersionOf(admin: Page, product: string): Promise<string> {
  const answer = await admin.request.get(`/api/v1/admin/catalog/products/${product}`)
  const { skus } = (await answer.json()) as { skus: { id: string }[] }
  return skus[0]!.id
}

/** Whether the keyboard is inside the open drawer, or nowhere: never on the page behind it. */
const staysInside = (page: Page) =>
  page.evaluate(() => {
    const focused = document.activeElement
    return focused === null || focused === document.body || focused.closest('dialog[open]') !== null
  })

/** Whether the number over the icon covers the word of the button, where the word shows. */
const coversTheWord = (cart: Locator) =>
  cart.evaluate((button) => {
    const word = button.querySelector('span')!
    const number = button.nextElementSibling
    // On a phone, only a screen reader has the word.
    if (number === null || getComputedStyle(word).position === 'absolute') return false
    const one = number.getBoundingClientRect()
    const other = word.getBoundingClientRect()
    return (
      one.right > other.left &&
      one.left < other.right &&
      one.bottom > other.top &&
      one.top < other.bottom
    )
  })

test('the cart button counts what is in the cart, and its drawer changes it on any page', async ({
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
  const pocket = await sell(admin, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category: { id: await add(admin, 'categories', { name: `Phones ${own}` }) },
    brand: { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) },
    pricePaise: 999_900,
  })
  await postOnce(
    admin,
    `/api/v1/admin/inventory/stock/${await onlyVersionOf(admin, pocket.id)}/receipts`,
    { quantity: 5 },
  )
  const address = `/p/zorvex-${own}-pocket-${own}`
  const main = page.getByRole('main')
  const cart = page.getByRole('banner').getByRole('button', { name: /^Cart/ })
  // Beside the button, over the corner of its icon, and hidden from screen readers, whose name of the button says it.
  const count = cart.locator('xpath=following-sibling::span')
  const drawer = page.getByRole('dialog', { name: 'Your cart' })
  const line = drawer.getByRole('listitem').filter({ hasText: `Pocket ${own}` })
  const summary = drawer.getByRole('region', { name: 'Summary' })
  const next = browserName === 'webkit' ? 'Alt+Tab' : 'Tab'

  // A stranger's cart holds nothing, and the button shows no number.
  await page.goto(address)
  await expect(cart).toHaveAccessibleName('Cart')
  await expect(cart).toHaveText('Cart')
  await expect(count).toHaveCount(0)

  // "Add to cart" there, and the number follows without a new page.
  await main.getByRole('button', { name: 'Add to cart' }).click()
  await expect(main.getByText('Added to your cart.')).toBeVisible()
  await expect(cart).toHaveAccessibleName('Cart, 1 item')
  await expect(cart).toHaveText('Cart')
  await expect(count).toHaveText('1')
  expect(await coversTheWord(cart)).toBe(false)
  await look()

  // With the keyboard alone, from the top of a new page.
  await page.goto(address)
  await expect(cart).toHaveAccessibleName('Cart, 1 item')
  await goByKeyboard(cart, browserName)
  await page.keyboard.press('Enter')
  await expect(drawer).toBeVisible()
  await expect(drawer.getByRole('button', { name: 'Close' })).toBeFocused()
  await expect(line).toContainText(`Pocket ${own}`)
  await expect(line).toContainText('₹9,999 each')
  await expect(line.getByRole('group', { name: `Quantity of Pocket ${own}` })).toHaveText('1')
  // The photo says nothing that the name beside it does not, so it is no image for a screen reader.
  await expect(line.locator('img')).toBeVisible()
  await expect(summary).toContainText('Subtotal (1 item)₹9,999')
  await expect(summary.getByRole('link', { name: 'Go to checkout' })).toHaveAttribute(
    'href',
    '/checkout',
  )
  await expect(summary.getByRole('link', { name: 'View cart' })).toHaveAttribute('href', '/cart')
  for (let press = 0; press < 8; press++) {
    await page.keyboard.press(next)
    expect(await staysInside(page), 'the keyboard went to the page behind the drawer').toBe(true)
  }
  await look()

  // Plus, and the line, the sum and the number follow, while the keyboard stays.
  const more = line.getByRole('button', { name: `One more Pocket ${own}` })
  await drawer.getByRole('button', { name: 'Close' }).focus()
  await goByKeyboard(more, browserName)
  await page.keyboard.press('Enter')
  await expect(line.getByRole('group')).toHaveText('2')
  await expect(summary).toContainText('Subtotal (2 items)₹19,998')
  await expect(cart).toHaveAccessibleName('Cart, 2 items')
  await expect(count).toHaveText('2')
  await expect(drawer.getByRole('status')).toHaveText(`Pocket ${own}: 2 in your cart.`)
  await expect(more).toBeFocused()

  // Escape closes it, and the keyboard is back on the button.
  await page.keyboard.press('Escape')
  await expect(drawer).toBeHidden()
  await expect(cart).toBeFocused()

  // The price goes up, and the drawer asks anew when it opens.
  await pocket.changePrice(1_049_900)
  await admin.close()
  await page.keyboard.press('Enter')
  await expect(line).toContainText('The price went up from ₹9,999 to ₹10,499 since you chose it.')
  await expect(drawer).toContainText(
    '1 thing in your cart has changed since you chose it. Its line says how.',
  )
  await expect(summary).toContainText('₹20,998')
  await look()
  await line.getByRole('button', { name: `OK, keep Pocket ${own} at the new price` }).click()
  await expect(line).not.toContainText('The price went up')
  await expect(line.getByText('₹10,499 each')).toBeFocused()

  // The page of the cart shows what the drawer showed.
  await summary.getByRole('link', { name: 'View cart' }).click()
  await expect(page).toHaveURL(/\/cart$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your cart')
  await expect(drawer).toBeHidden()
  const onPage = main.getByRole('listitem').filter({ hasText: `Pocket ${own}` })
  await expect(onPage.getByRole('group')).toHaveText('2')
  await expect(onPage).toContainText('₹10,499 each')
  await expect(onPage).not.toContainText('The price went up')
  await look()

  // Over the page of the cart, the drawer takes the line out, and the page behind follows. With the keyboard, because
  // Safari gives a button no focus when it is clicked, so the focus would go back elsewhere when the drawer closes.
  await cart.focus()
  await page.keyboard.press('Enter')
  await line.getByRole('button', { name: `Remove Pocket ${own}` }).click()
  await expect(drawer.getByRole('heading', { name: 'Your cart is empty' })).toBeVisible()
  await expect(
    drawer.getByRole('heading', { level: 2, name: 'Your cart', exact: true }),
  ).toBeFocused()
  await expect(cart).toHaveAccessibleName('Cart')
  await expect(count).toHaveCount(0)
  await look()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your cart is empty')
  await expect(cart).toBeFocused()
  await look()
})

test('the drawer comes in without moving when the device asks for less motion', async ({
  page,
}) => {
  const cart = page.getByRole('banner').getByRole('button', { name: /^Cart/ })
  const drawer = page.getByRole('dialog', { name: 'Your cart' })
  const lasts = () =>
    drawer.evaluate((panel) => parseFloat(getComputedStyle(panel).transitionDuration))

  // First as usual, so that the next part does not pass only because nothing ever slides.
  await page.goto('/cart')
  await cart.click()
  await expect(drawer).toBeVisible()
  expect(await lasts()).toBeGreaterThan(0.1)

  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.reload()
  await cart.click()
  await expect(drawer).toBeVisible()
  expect(await lasts()).toBeLessThan(0.001)
})
