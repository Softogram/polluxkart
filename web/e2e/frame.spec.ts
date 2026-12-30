import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, PASSWORD, put } from './shopper'

const header = (page: Page) => page.getByRole('banner')
const footer = (page: Page) => page.getByRole('contentinfo')
// On a laptop "All categories" in the second row, and on a phone the icon (#408).
const openMenu = (page: Page) => page.getByRole('button', { name: /^(All categories|Categories)$/ })
const menu = (page: Page) => page.getByRole('dialog', { name: 'Categories' })

/** The menu shows only what has something on sale. Returns the name of a new category. */
async function newCategory(page: Page): Promise<string> {
  const own = ownLetters()
  await becomeAdmin(page)
  await sell(page, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category: `Kind ${own}`,
    brand: `Brand ${own}`,
    pricePaise: 999_900,
  })
  await page.context().clearCookies()
  return `Kind ${own}`
}

test('the menu leads to a category by thumb, by keyboard, and without JavaScript', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const category = await newCategory(page)
  // The website hears of the new category after the save, so a kept page may not name it for a moment. GitHub's
  // run of #161 opened the menu before, and waited in vain on a page that had been built without it.
  await expect(async () => {
    expect(await (await page.request.get('/about')).text()).toContain(category)
  }).toPass()

  await page.goto('/about')
  await look()
  await expect(menu(page)).toBeHidden()
  await openMenu(page).click()
  await look()
  await menu(page).getByRole('link', { name: category }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(category)
  // The header is the same one as before, and its menu must not cover the new page.
  await expect(menu(page)).toBeHidden()
  await expect(page.getByRole('article')).toContainText('₹9,999')
  await look()

  await openMenu(page).focus()
  await page.keyboard.press('Enter')
  await expect(menu(page)).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(menu(page)).toBeHidden()
  await expect(openMenu(page)).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(menu(page)).toBeVisible()
  await stayInside(page)
  await menu(page).getByRole('link', { name: category }).focus()
  await page.keyboard.press('Enter')
  await expect(menu(page)).toBeHidden()

  const { baseURL, viewport, userAgent, isMobile, hasTouch } = test.info().project.use
  const plain = await browser.newPage({
    ...{ baseURL, viewport, userAgent, isMobile, hasTouch },
    javaScriptEnabled: false,
    ignoreHTTPSErrors: true,
  })
  await plain.goto('/about')
  await openMenu(plain).click()
  await expect(menu(plain)).toBeVisible()
  await menu(plain).getByRole('button', { name: 'Close' }).click()
  await expect(menu(plain)).toBeHidden()
  await openMenu(plain).click()
  await menu(plain).getByRole('link', { name: category }).click()
  await expect(plain.getByRole('heading', { level: 1 })).toHaveText(category)
  await plain.getByRole('searchbox').fill('a phone that nobody sells')
  await plain.getByRole('button', { name: 'Search' }).click()
  await expect(plain).toHaveURL('/search?q=a+phone+that+nobody+sells')
  await header(plain).getByRole('link', { name: 'Account' }).click()
  await expect(plain).toHaveURL('/login?next=%2Faccount')
  await plain.close()
})

// B2 of issue 408
test('a laptop shows the categories in the header, and a phone keeps them in the menu', async ({
  page,
  look,
}) => {
  test.slow()
  const category = await newCategory(page)
  await expect(async () => {
    expect(await (await page.request.get('/about')).text()).toContain(category)
  }).toPass()
  await page.goto('/about')
  const row = header(page).getByRole('navigation', { name: 'Categories' })
  const wishlist = header(page).getByRole('link', { name: 'Wishlist' })

  if (page.viewportSize()!.width < 1024) {
    await expect(row).toBeHidden()
    await expect(wishlist).toBeHidden()
    await expect(
      header(page).getByRole('button', { name: 'Categories', exact: true }),
    ).toBeVisible()
    return
  }
  // The shop keeps its categories between runs, so the row may be longer than the screen: it scrolls inside
  // itself, and the keyboard brings each link into sight.
  await expect(header(page).getByRole('button', { name: 'All categories' })).toBeVisible()
  const link = row.getByRole('link', { name: category })
  await link.focus()
  await expect(link).toBeInViewport()
  await look()
  await link.press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(category)

  await header(page).getByRole('link', { name: 'Wishlist' }).click()
  await expect(page).toHaveURL('/login?next=%2Faccount%2Fwishlist')
})

// B1 of issue 408
test('every part of a page lines up at the width that the owner picked', async ({ page }) => {
  await page.goto('/cart')
  const parts = page.locator('header > div:first-child, main, footer > div')
  await expect(parts).toHaveCount(3)

  const { screen, boxes } = await parts.evaluateAll((all) => ({
    screen: document.documentElement.clientWidth,
    boxes: all.map((part) => {
      const { left, width } = part.getBoundingClientRect()
      const { paddingLeft, paddingRight } = getComputedStyle(part)
      return [Math.round(left), Math.round(width), paddingLeft, paddingRight]
    }),
  }))
  // 1,280 pixels with 32 at each side on a laptop, and 16 at each side on a phone.
  const wanted =
    screen >= 1280 + 64
      ? [Math.round((screen - 1280) / 2), 1280, '32px', '32px']
      : [0, screen, '16px', '16px']
  expect(boxes).toEqual([wanted, wanted, wanted])
})

/** The Tab key goes from one to the next, and after the last it begins anew or goes to the browser's own bar. */
async function stayInside(page: Page) {
  // A button that opens the categories inside one is a summary (#437).
  const targets = await menu(page).locator('a:visible, button:visible, summary:visible').count()
  for (let press = 0; press < targets + 2; press++) {
    await page.keyboard.press('Tab')
    const outside = await page.evaluate(() => {
      const focused = document.activeElement
      return focused === document.body || focused?.closest('dialog') ? null : focused?.outerHTML
    })
    expect(outside).toBeNull()
  }
}

test('a press beside the menu closes it, and the page behind it stays where it is', async ({
  page,
}) => {
  test.slow()
  await newCategory(page)
  await page.goto('/about')
  await openMenu(page).click()

  // There is nothing behind it that the wheel or a thumb could move.
  await expect
    .poll(() => page.evaluate(() => getComputedStyle(document.documentElement).overflow))
    .toBe('hidden')
  const { width, height } = page.viewportSize()!
  await page.mouse.click(width - 10, height / 2)

  await expect(menu(page)).toBeHidden()
})

test('every link above and below a page leads somewhere', async ({ page }) => {
  await page.goto('/about')
  const links = page.locator('header a, footer a, dialog a')
  const all = await links.evaluateAll((all) => all.map((link) => (link as HTMLAnchorElement).href))
  // Who sells may stand below the page (#171): its email opens the email app, and its phone calls.
  const apps = all.filter((address) => /^(mailto|tel):/.test(address))
  const addresses = all.filter((address) => !apps.includes(address))

  for (const address of apps)
    expect(address).toMatch(/^(mailto:[^@\s]+@[^@\s]+|tel:\+91[6-9]\d{9})$/)
  expect(addresses.length).toBeGreaterThan(3)
  for (const address of new Set(addresses)) {
    expect(new URL(address).origin).toBe(new URL(page.url()).origin)
    expect((await page.request.get(address)).status(), address).toBe(200)
    expect(address).not.toMatch(/#/)
  }
})

test('the first press of Tab offers a way past the header', async ({ page, look }) => {
  await page.goto('/login')
  const skip = page.getByRole('link', { name: 'Skip to content' })
  await skip.focus()
  await expect(skip).toBeInViewport()
  await look()

  await page.keyboard.press('Enter')
  await page.keyboard.press('Tab')

  const inContent = () => page.evaluate(() => document.activeElement?.closest('#content') !== null)
  expect(await inContent()).toBe(true)
})

test('the header stays in sight where there is room for it', async ({ page }) => {
  await page.goto('/register')
  const isLaptop = page.viewportSize()!.width >= 1024

  await footer(page).scrollIntoViewIfNeeded()
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))

  await expect(footer(page)).toBeInViewport()
  if (isLaptop) await expect(header(page)).toBeInViewport({ ratio: 1 })
  else await expect(header(page)).not.toBeInViewport()
})

test('a shopper signs in and comes back, and the header knows them', async ({ page, look }) => {
  const email = await becomeShopper(page)
  await put(page, '/api/v1/me/name', { name: 'Priya Venkatasubramanian Sharma' })
  await page.context().clearCookies()

  await page.goto('/search?q=a+phone+that+nobody+sells')
  await header(page).getByRole('link', { name: 'Sign in' }).click()
  await page.getByLabel('Email address').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.keyboard.press('Enter')

  await expect(page).toHaveURL('/search?q=a+phone+that+nobody+sells')
  const account = header(page).getByRole('link', {
    name: 'Account of Priya Venkatasubramanian Sharma',
  })
  await expect(account).toBeVisible()
  await look()

  await account.click()
  await expect(page).toHaveURL('/account')
  await page.getByLabel('Your name (optional)').fill('Rahul')
  await page.getByRole('button', { name: 'Save your name' }).click()
  await expect(header(page).getByRole('link', { name: 'Account of Rahul' })).toBeVisible()

  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL('/')
  await expect(header(page).getByRole('link', { name: 'Sign in' })).toBeVisible()
})
