import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { filterButton, isBesideThePage, openFilters } from './filters'
import { fillEarbuds } from './shelf'
import { expect, test } from './shop'
import { put } from './shopper'

/** Two pages of them. */
const MANY = 26

let own: string
let quilpo: string

test.beforeAll(async ({ browser }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.setTimeout(90_000)
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  ;({ own, quilpo } = await fillEarbuds(admin, MANY))
  await admin.close()
})

const earbuds = () => `/c/earbuds-${own}`
const products = (page: Page) => page.getByRole('article')
const count = (page: Page) => page.getByRole('status')
const form = (page: Page) => page.getByRole('form', { name: 'Filter and sort' })
const choice = (page: Page, name: string) => form(page).getByRole('checkbox', { name })
const folded = (page: Page, name: string) => form(page).getByText(name, { exact: true })
const submit = (page: Page) => form(page).getByRole('button', { name: /^Show/ })

/** A press on a label, because that is where a thumb lands. */
const tick = (page: Page, name: string) => form(page).getByText(name).click()

test('a shopper finds earbuds by thumb: pages, filters, an order, and back again', async ({
  page,
  look,
}) => {
  await page.goto(`/c/audio-${own}`)
  await expect(count(page)).toContainText(`${MANY} products`)
  await look()
  await page
    .getByRole('navigation', { name: `Inside Audio ${own}` })
    .getByRole('link')
    .click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Earbuds ${own}`)
  await expect(products(page).first()).toContainText(`Buds ${MANY}`)
  await look()

  await page.getByRole('link', { name: 'Next page' }).click()
  await expect(page.getByText('Page 2 of 2')).toBeVisible()
  await expect(products(page)).toHaveCount(MANY - 24)
  await expect(page).toHaveTitle(`Earbuds ${own}, page 2 | PolluxKart`)

  await openFilters(page)
  await tick(page, `Zorvex ${own} (13)`)
  await folded(page, 'Country of origin').click()
  await tick(page, 'China (8)')
  // Nothing changes before the button is pressed, but it says what will be there.
  await expect(submit(page)).toHaveText('Show 4 results')
  await expect(page).toHaveURL(`${earbuds()}?page=2`)
  await look()
  await submit(page).click()
  await expect(products(page)).toHaveCount(4)
  await expect(page).toHaveURL(`${earbuds()}?brand=zorvex-${own}&country=CN`)
  // The panel of a phone makes room for what it found.
  if (!isBesideThePage(page)) await expect(form(page)).toBeHidden()
  await look()

  // Somebody else who gets the link sees the same, and nothing that was ticked but never shown.
  await openFilters(page)
  await tick(page, `Quilpo ${own} (4)`)
  await page.reload()
  await expect(products(page)).toHaveCount(4)
  await openFilters(page)
  await expect(choice(page, 'China (4)')).toBeChecked()
  await expect(choice(page, `Quilpo ${own} (4)`)).not.toBeChecked()
  await form(page).getByLabel('Sort by').selectOption('Price, lowest first')
  await submit(page).click()
  await expect(products(page).first()).toContainText('Buds 6')
  await expect(products(page).first()).toContainText('Origin: China')

  await page.getByRole('link', { name: 'Take away China' }).click()
  await expect(products(page)).toHaveCount(13)
  await openFilters(page)
  await folded(page, 'Country of origin').click()
  await expect(choice(page, 'China (4)')).not.toBeChecked()
  await form(page).getByLabel('Highest price in rupees').fill('150')
  await submit(page).click()
  await expect(page.getByText('Nothing matches your filters')).toBeVisible()
  await look()
  await page.getByRole('link', { name: 'Clear filters' }).click()
  await expect(products(page).first()).toContainText('Buds 1 ')

  // Every change of the filters was one and the same page.
  await page.goBack()
  await expect(page).toHaveURL(earbuds())
  await expect(products(page).first()).toContainText(`Buds ${MANY}`)
})

test('the filters work with the keyboard alone, which never hides', async ({
  page,
  browserName,
}) => {
  // Safari goes to a link or a box with this key only, unless somebody changes its settings.
  const next = browserName === 'webkit' ? 'Alt+Tab' : 'Tab'
  const goTo = async (wanted: ReturnType<typeof choice>) => {
    for (let press = 0; press < 40; press++) {
      if (await wanted.evaluate((one) => one === document.activeElement)) return
      await page.keyboard.press(next)
      expect(await page.evaluate(whatCoversTheFocus)).toBeNull()
    }
    throw new Error('the key never came there')
  }
  await page.goto(earbuds())
  if (!isBesideThePage(page)) {
    await filterButton(page).focus()
    await page.keyboard.press('Enter')
    await expect(form(page)).toBeVisible()
  }

  await goTo(choice(page, `Zorvex ${own} (13)`))
  await page.keyboard.press('Space')
  await goTo(form(page).locator('summary', { hasText: 'Waterproof' }))
  await page.keyboard.press('Enter')
  await goTo(choice(page, 'Yes (6)'))
  await page.keyboard.press('Space')
  await expect(submit(page)).toHaveText('Show 6 results')
  await goTo(submit(page))
  await page.keyboard.press('Enter')

  await expect(products(page)).toHaveCount(6)
  if (!isBesideThePage(page)) await expect(filterButton(page)).toBeFocused()
  await expect(page.getByRole('link', { name: 'Take away Waterproof: Yes' })).toBeVisible()
})

/** Runs inside the page. The button at the bottom of the filters stays where it is, and the rest moves below it. */
function whatCoversTheFocus(): string | null {
  const focused = document.activeElement!
  if (focused === document.body) return null
  const { left, top, width, height } = focused.getBoundingClientRect()
  const seen = document.elementFromPoint(left + width / 2, top + height / 2)
  return seen === null || focused.contains(seen) || seen.contains(focused) ? null : seen.outerHTML
}

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })

  test('the filters and the pages work too', async ({ page }) => {
    await page.goto(earbuds())
    await openFilters(page)
    await tick(page, `Zorvex ${own} (13)`)
    await folded(page, 'Country of origin').click()
    await tick(page, 'China (8)')
    await submit(page).click()

    await expect(products(page)).toHaveCount(4)
    await openFilters(page)
    await expect(choice(page, 'China (4)')).toBeChecked()
    if (!isBesideThePage(page)) await page.getByRole('button', { name: 'Close' }).click()
    await page.getByRole('link', { name: 'Take away China' }).click()
    await expect(products(page)).toHaveCount(13)
    await page.getByRole('link', { name: 'Take away Zorvex' }).click()
    await page.getByRole('link', { name: 'Next page' }).click()
    await expect(products(page)).toHaveCount(MANY - 24)
  })
})

test('a brand with a new name has it on the pages of its categories too', async ({
  page,
  browser,
}) => {
  const brand = products(page)
    .nth(1)
    .getByText(/Quilpo/)
  await page.goto(earbuds())
  await expect(brand).toHaveText(`Quilpo ${own}`)

  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const address = `/api/v1/admin/catalog/brands/${quilpo}`
  await put(admin, `${address}?version=0`, { name: `Quilpo Sound ${own}` })
  await admin.close()

  // The API tells the website a moment after something was saved.
  await expect(async () => {
    await page.reload()
    expect(await brand.textContent()).toBe(`Quilpo Sound ${own}`)
  }).toPass()
})
