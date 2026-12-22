import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { goByKeyboard, whatCoversTheFocus } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { postOnce } from './shopper'

let own = ''

/** The id of the one version of a product. */
async function onlyVersionOf(admin: Page, product: string): Promise<string> {
  const answer = await admin.request.get(`/api/v1/admin/catalog/products/${product}`)
  const { skus } = (await answer.json()) as { skus: { id: string }[] }
  return skus[0]!.id
}

/** What somebody reads before they buy, long enough to fill several screens of a phone. */
const DESCRIPTION = Array.from(
  { length: 12 },
  (_, number) =>
    `Part ${number + 1}: the screen, the battery and the camera, said in enough words to fill some lines on a phone.`,
).join('\n\n')

/** A phone with five in the shop, and one that was never received. */
test.beforeAll(async ({ browser }) => {
  // The command that makes somebody an admin starts a second copy of the API. This is the time of the hook alone.
  test.setTimeout(120_000)
  own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  const brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  const pocket = await sell(admin, {
    ...{ name: `Pocket ${own}`, modelNumber: `PK-${own}`, category, brand },
    ...{ pricePaise: 999_900, description: DESCRIPTION },
  })
  await postOnce(
    admin,
    `/api/v1/admin/inventory/stock/${await onlyVersionOf(admin, pocket.id)}/receipts`,
    { quantity: 5 },
  )
  await sell(admin, {
    ...{ name: `Gone ${own}`, modelNumber: `GN-${own}`, category, brand },
    ...{ pricePaise: 499_900, description: DESCRIPTION },
  })
  await admin.close()
})

const pocket = () => `/p/zorvex-${own}-pocket-${own}`
const gone = () => `/p/zorvex-${own}-gone-${own}`
/** The bar where it shows, and the bar also while it is hidden. */
const bar = (page: Page) => page.getByRole('region', { name: 'Price and cart' })
const barEvenHidden = (page: Page) =>
  page.getByRole('region', { name: 'Price and cart', includeHidden: true })
const compare = (page: Page) => page.getByRole('region', { name: 'Compare' })
const box = (page: Page, name: string) =>
  page.getByRole('main').getByRole('checkbox', { name: `Compare ${name} ${own}` })
/** Far below the price block, where the law's details stand. */
const readOn = (page: Page) =>
  page.getByRole('main').getByRole('region', { name: 'Product details' }).scrollIntoViewIfNeeded()

/** The lowest point of one box is not below the highest point of the other. */
async function standsAbove(page: Page, upper: string, lower: string) {
  const [one, other] = await page.evaluate(
    ([upper, lower]) =>
      [upper!, lower!].map((selector) => {
        const { top, bottom } = document.querySelector(selector)!.getBoundingClientRect()
        return { top, bottom }
      }),
    [upper, lower],
  )
  expect(one!.bottom, `${upper} reaches into ${lower}`).toBeLessThanOrEqual(other!.top + 0.5)
}

test('on a phone the price and its button stay in reach once the price block is out of sight', async ({
  page,
  look,
  isMobile,
}) => {
  const main = page.getByRole('main')
  const cart = page.getByRole('banner').getByRole('button', { name: /^Cart/ })
  await page.goto(pocket())
  // Our script has arrived when the bar is there, and it is hidden while the price block is in sight. On an iPhone
  // the price block begins below the first screen, so the bar is there at first: see the next test.
  await expect(barEvenHidden(page)).toBeAttached()
  await main.getByText('₹9,999', { exact: true }).scrollIntoViewIfNeeded()
  await expect(barEvenHidden(page)).toBeHidden()

  await readOn(page)
  if (!isMobile) {
    // A laptop has the price beside the pictures, and the header with the cart at the top.
    await expect(main.getByText('₹9,999', { exact: true })).not.toBeInViewport()
    await expect(barEvenHidden(page)).toBeHidden()
    return
  }
  await expect(bar(page)).toBeInViewport({ ratio: 1 })
  await expect(bar(page)).toContainText('₹9,999MRP ₹12,999')
  await expect(bar(page).locator('s')).toHaveText('₹12,999')
  await look()

  await bar(page)
    .getByRole('button', { name: `Add to cart Zorvex ${own} Pocket ${own}`, exact: true })
    .click()
  await expect(bar(page).getByRole('status')).toHaveText('Added to your cart. Go to your cart')
  await expect(cart).toHaveAccessibleName('Cart, 1 item')
  await expect(main.getByText('Added to your cart.')).toHaveCount(0)
  await look()

  // Back at the price block, the bar goes again. Chrome gives a pressed button the focus, which would keep it.
  await page.evaluate(() => (document.activeElement as HTMLElement | null)?.blur())
  await main.getByRole('heading', { level: 1 }).scrollIntoViewIfNeeded()
  await expect(barEvenHidden(page)).toBeHidden()
})

test('when the price block begins below the first screen, the bar is there from the start', async ({
  page,
  look,
  isMobile,
}) => {
  // Low enough that the pictures fill the first screen of every phone.
  await page.setViewportSize({ width: page.viewportSize()!.width, height: 480 })
  await page.goto(pocket())
  await expect(barEvenHidden(page)).toBeAttached()
  if (!isMobile) {
    // A laptop has the price beside the pictures, on the first screen, and no bar anyway.
    await expect(barEvenHidden(page)).toBeHidden()
    return
  }
  await expect(page.getByRole('main').getByText('₹9,999', { exact: true })).not.toBeInViewport()
  await expect(bar(page)).toBeInViewport({ ratio: 1 })
  await expect(bar(page)).toContainText('₹9,999MRP ₹12,999')
  await look()
})

test('the bar stands above the bar of compare, and neither covers the footer', async ({
  page,
  look,
  isMobile,
}) => {
  await page.goto(pocket())
  await box(page, 'Pocket').check()
  await expect(compare(page)).toContainText('One product chosen')

  await readOn(page)
  await expect(compare(page)).toBeInViewport({ ratio: 1 })
  if (isMobile) {
    await expect(bar(page)).toBeInViewport({ ratio: 1 })
    await standsAbove(page, '[aria-label="Price and cart"]', '[aria-label="Compare"]')
  }
  await look()

  // At the end of the page, the band stands above the footer, and every link there takes a press.
  const footer = page.getByRole('contentinfo')
  await footer.getByRole('link').last().scrollIntoViewIfNeeded()
  await footer.getByRole('link').last().click({ trial: true })
  await standsAbove(page, '[aria-label="Compare"]', 'footer')
  await look()
})

test('the keyboard goes past the bars, and they never stand over where it is', async ({
  page,
  browserName,
  isMobile,
}) => {
  const back = browserName === 'webkit' ? 'Alt+Shift+Tab' : 'Shift+Tab'
  await page.goto(pocket())
  await expect(barEvenHidden(page)).toBeAttached()
  await box(page, 'Pocket').check()

  // From the top of the page to the footer, with the bar of compare there the whole way.
  await page.getByRole('link', { name: 'Skip to content' }).focus()
  await goByKeyboard(page.getByRole('contentinfo').getByRole('link').first(), browserName)
  // And back into the bars, which now stand at the end of the page. The bar comes a moment after the page moved,
  // when the browser says that the price block went out of sight: as soon as somebody can see it, the keyboard can
  // reach it. Before that, the key leads to the page above, which brings the price block back.
  if (isMobile) await expect(bar(page)).toBeVisible()
  await page.keyboard.press(back)
  await expect(compare(page).getByRole('button', { name: 'Clear' })).toBeFocused()
  if (isMobile) {
    await page.keyboard.press(back)
    await expect(bar(page).getByRole('button', { name: /^Add to cart/ })).toBeFocused()
  }
  expect(await page.evaluate(whatCoversTheFocus)).toBeNull()
})

test('a box ticked with the keyboard at the bottom of the screen stays above the bar that it brings', async ({
  page,
  browserName,
}) => {
  // Low enough that the box can stand at the very bottom.
  await page.setViewportSize({ width: page.viewportSize()!.width, height: 480 })
  await page.goto(`/c/phones-${own}`)
  const ticked = page.getByRole('checkbox', { name: `Compare Gone ${own}` })
  await goByKeyboard(ticked, browserName)
  // Where the keyboard leaves it when it comes from above: at the bottom of the screen.
  await ticked.evaluate((element) => element.scrollIntoView({ block: 'end' }))
  await expect(compare(page)).toBeHidden()

  await page.keyboard.press('Space')

  await expect(ticked).toBeChecked()
  await expect(compare(page)).toBeVisible()
  await expect.poll(() => page.evaluate(whatCoversTheFocus)).toBeNull()
})

test('a version out of stock says so in the bar, and has no button', async ({
  page,
  look,
  isMobile,
}) => {
  await page.goto(gone())
  await expect(page.getByRole('main').getByText('Out of stock', { exact: true })).toBeVisible()
  await expect(barEvenHidden(page)).toBeAttached()

  await readOn(page)
  if (!isMobile) {
    await expect(barEvenHidden(page)).toBeHidden()
    return
  }
  await expect(bar(page)).toBeInViewport({ ratio: 1 })
  await expect(bar(page)).toHaveText('₹4,999MRP ₹12,999Out of stock')
  await expect(bar(page).getByRole('button')).toHaveCount(0)
  await look()
})
