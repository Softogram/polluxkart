import { becomeAdmin } from './authenticator'
import { isBesideThePage } from './filters'
import { adminMenu, areaLink } from './admin-frame'
import { expect, test } from './shop'
import { becomeShopper } from './shopper'

// F7 of docs/design/test/issue-424-admin-orders-look.md
test('the menu of admin names every area, marks the open one, and leads there by thumb and without JavaScript', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  await becomeAdmin(page)
  const menu = page.getByRole('navigation', { name: 'Admin' })

  await page.goto('/admin')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Start')
  if (isBesideThePage(page)) {
    // On a laptop the menu stands at the left, and stays in sight when the page goes down.
    await expect(menu).toBeVisible()
    const left = await menu.boundingBox()
    const main = await page.getByRole('main').boundingBox()
    expect(left!.x + left!.width).toBeLessThanOrEqual(main!.x)
    await expect(page.getByRole('button', { name: 'Admin menu' })).toBeHidden()
  } else {
    // On a phone the bar at the top has the button of the menu, the logo, and the bag of the orders to pack.
    await expect(menu).toBeHidden()
    await expect(page.getByRole('banner').getByRole('link', { name: /^Orders/ })).toHaveAttribute(
      'href',
      '/admin/orders?sort=OLDEST&status=CONFIRMED',
    )
  }
  await look()

  const shown = await adminMenu(page)
  await expect(areaLink(shown, 'Start')).toHaveAttribute('aria-current', 'page')
  for (const group of ['Every day', 'What you sell', 'Delivery and payment', 'The shop'])
    await expect(shown.getByRole('heading', { name: group })).toBeVisible()
  await look()
  await areaLink(shown, 'Brands').click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Brands')
  // A link of the menu closes it on a phone, and the new page has its area open.
  if (!isBesideThePage(page)) await expect(menu).toBeHidden()
  const again = await adminMenu(page)
  await expect(areaLink(again, 'Brands')).toHaveAttribute('aria-current', 'page')
  await expect(areaLink(again, 'Start')).not.toHaveAttribute('aria-current', /.+/)

  // A page inside an area has that area open, without being its page.
  await page.goto('/admin/products/new')
  await expect(areaLink(await adminMenu(page), 'Products')).toHaveAttribute('aria-current', 'true')

  // Without JavaScript too.
  const { baseURL, viewport, userAgent, isMobile, hasTouch } = test.info().project.use
  const plain = await browser.newPage({
    ...{ baseURL, viewport, userAgent, isMobile, hasTouch },
    storageState: await page.context().storageState(),
    javaScriptEnabled: false,
    ignoreHTTPSErrors: true,
  })
  try {
    await plain.goto('/admin')
    const plainMenu = await adminMenu(plain)
    await areaLink(plainMenu, 'Couriers').click()
    await expect(plain.getByRole('heading', { level: 1 })).toHaveText('Couriers')
  } finally {
    await plain.close()
  }
})

// F6
test.describe('for a shopper', () => {
  // The browser writes down the answer "not found" of the page itself.
  test.use({ expectedErrors: [/status of 404/] })

  test('a shopper sees no frame, only that the page is not there', async ({ page }) => {
    await becomeShopper(page)
    const answer = await page.goto('/admin/orders/PK0000-00000')
    expect(answer!.status()).toBe(404)
    await expect(page.getByRole('navigation', { name: 'Admin' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Admin menu' })).toHaveCount(0)
    await expect(page.getByRole('main')).toContainText('We could not find this page')
  })
})
