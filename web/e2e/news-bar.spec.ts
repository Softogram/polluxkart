import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { expect, test } from './shop'
import { put } from './shopper'

const BAR = '/api/v1/admin/catalog/news-bar'
const HOLIDAY = 'No deliveries on 26 January. Orders placed before go out on 27 January.'

/** One page of each kind: the shop, signing in, an account, the cart, a page about the shop, and none at all. */
const PAGES = ['/', '/search?q=phone', '/login', '/account', '/cart', '/about', '/no-such-page']

// The page that does not exist answers 404, also with the bar above it.
test.use({ expectedErrors: [/status of 404/] })

const bar = (page: Page) => page.getByRole('region', { name: 'News', exact: true })

/** Through the API. Without a sentence as a new shop has it, because other tests look at the same pages. */
async function write(admin: Page, sentence: string | null) {
  const { version } = (await (await admin.request.get(BAR)).json()) as { version: number }
  await put(admin, `${BAR}?version=${version}`, { sentence })
}

/**
 * Types the sentence and saves it, and waits until the page shows it as the shop keeps it: the refresh after a save
 * draws a new field. Safari breaks off a page that a test leaves while it still refreshes.
 */
async function save(admin: Page, sentence: string, news: string) {
  const form = admin.getByRole('region', { name: 'Change the bar' })
  const field = form.getByLabel('Sentence (optional)')
  await field.evaluate((old) => old.setAttribute('data-before-the-save', ''))
  await field.fill(sentence)
  await form.getByRole('button', { name: 'Save' }).click()
  await expect(form.getByRole('status')).toHaveText(news)
  await expect(form.locator('[data-before-the-save]')).toHaveCount(0)
}

/** The website hears of a change shortly after the save: no visitor waits five minutes for it. */
async function untilTheFrontPageSays(page: Page, sentence: string | null) {
  await expect(async () => {
    await page.goto('/')
    if (sentence) await expect(bar(page)).toHaveText(sentence, { timeout: 500 })
    else await expect(bar(page)).toHaveCount(0, { timeout: 500 })
  }).toPass({ timeout: 10_000 })
}

/** It stands at the very top, and the header begins where it ends. */
async function standsAboveTheHeader(page: Page) {
  const above = (await bar(page).boundingBox())!
  const header = (await page.getByRole('banner').boundingBox())!
  expect(above.y).toBe(0)
  expect(above.width).toBe(await page.evaluate(() => document.documentElement.clientWidth))
  expect(Math.abs(header.y - above.height)).toBeLessThan(1)
}

// Rows E1 to E5 of docs/design/test/issue-438-news-bar.md.
test('an admin writes one sentence, every page for shoppers shows it above the header, and without it there is no bar', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  await becomeAdmin(page)
  try {
    await write(page, null)
    await page.goto('/admin')
    await page
      .getByRole('navigation', { name: 'Admin' })
      .getByRole('link', { name: 'News bar' })
      .click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('News bar')
    const now = page.getByRole('region', { name: 'The bar now' })
    await expect(now).toContainText('There is no bar.')
    await look()

    await save(page, `  ${HOLIDAY} `, 'Saved. Every page for shoppers shows it.')
    await expect(bar(page)).toHaveText(HOLIDAY)
    await expect(page.getByLabel('Sentence (optional)')).toHaveValue(HOLIDAY)
    await look()
    // Admin has a frame of its own, so only the page of the bar shows it.
    await page.goto('/admin')
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    await expect(bar(page)).toHaveCount(0)

    await untilTheFrontPageSays(page, HOLIDAY)
    for (const address of PAGES) {
      await page.goto(address)
      // The cart, for one, comes after a moment in which it says that it loads.
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
      await expect(bar(page), address).toHaveText(HOLIDAY)
      await standsAboveTheHeader(page)
      await look()
    }

    // It scrolls away with the page. On a laptop the header stays, and takes its place.
    await page.goto('/')
    await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight))
    await expect(bar(page)).not.toBeInViewport()
    if (page.viewportSize()!.width >= 1024)
      await expect(page.getByRole('banner')).toBeInViewport({ ratio: 1 })

    // A stranger reads the same.
    const stranger = await browser.newPage()
    await stranger.goto('/p/no-such-product')
    await expect(bar(stranger)).toHaveText(HOLIDAY)
    await stranger.close()

    // The longest one that the shop takes, in one word: it breaks, and the page stays as wide as the screen.
    const longest = 'W'.repeat(120)
    await write(page, longest)
    await untilTheFrontPageSays(page, longest)
    await standsAboveTheHeader(page)
    await look()

    await page.goto('/admin/news-bar')
    await save(page, '', 'Saved. There is no bar now.')
    await expect(now).toContainText('There is no bar.')
    await untilTheFrontPageSays(page, null)
    expect((await page.getByRole('banner').boundingBox())!.y).toBe(0)
  } finally {
    await write(page, null)
  }
})
