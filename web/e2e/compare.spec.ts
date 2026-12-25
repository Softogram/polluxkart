import type { Page } from '@playwright/test'
import { SHOP_NAME } from '@/lib/shop'
import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'

let own = ''
let admin: Page
let leaving: Awaited<ReturnType<typeof sell>>

/** Six phones, and a cable that has nothing in common with them. One phone leaves the shop on the way. */
test.beforeAll(async ({ browser }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  own = ownLetters()
  admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  const brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  const field = (label: string, more: object) =>
    add(admin, `categories/${category.id}/fields`, {
      ...{ kind: 'NUMBER', label, group: 'Display', unit: null, choices: [] },
      ...{ filterable: false, comparable: true, variant: false, ...more },
    })
  const size = await field('Size', { unit: 'inches' })
  const refresh = await field('Refresh rate', { unit: 'Hz' })
  const waterproof = await field('Waterproof', { kind: 'YES_NO', group: 'Body' })
  const choices = ['Black', 'Green, matte']
  const colour = await field('Colour', { kind: 'CHOICE', choices, variant: true, group: 'Body' })
  const box = await field('Size of the box', { comparable: false })
  for (let number = 1; number <= 5; number++) {
    await sell(admin, {
      name: `Pocket ${number} ${own}`,
      modelNumber: `PK${number}-${own}`,
      category,
      brand,
      pricePaise: number * 100_000,
      specifications: [
        { field: size, number: 6 + number / 10 },
        { field: refresh, number: 120 },
        { field: box, number },
        ...(number === 2 ? [] : [{ field: waterproof, yesNo: true }]),
      ],
      versions: choices.slice(0, number).map((choice) => ({ options: { [colour]: choice } })),
    })
  }
  await sell(admin, {
    name: `Cable ${own}`,
    modelNumber: `CB-${own}`,
    category: `Cables ${own}`,
    brand,
    pricePaise: 19_900,
  })
  leaving = await sell(admin, {
    name: `Pocket 6 ${own}`,
    modelNumber: `PK6-${own}`,
    category,
    brand,
    pricePaise: 600_000,
    versions: [{ options: { [colour]: 'Black' } }],
  })
})

test.afterAll(() => admin.close())

const phones = () => `/c/phones-${own}`
const slug = (number: number) => `zorvex-${own}-pocket-${number}-${own}`
const comparisonOf = (...numbers: number[]) =>
  `/compare?${numbers.map((number) => `product=${slug(number)}`).join('&')}`
const box = (page: Page, name: string) =>
  page.getByRole('checkbox', { name: `Compare ${name} ${own}` })
const bar = (page: Page) => page.getByRole('region', { name: 'Compare' })
const compare = (page: Page) => bar(page).getByRole('link', { name: 'Compare' })
const names = (page: Page) => page.getByRole('columnheader')
const row = (page: Page, name: string) =>
  page.getByRole('row').filter({ has: page.getByRole('rowheader', { name, exact: true }) })
const valuesIn = (page: Page, name: string) => row(page, name).getByRole('cell').allInnerTexts()

/** A press beside the box, because that is where a thumb lands. The whole card around it is a link. */
const tick = async (page: Page, ...wanted: string[]) => {
  for (const name of wanted) {
    const card = page.getByRole('article').filter({ hasText: `${name} ${own}` })
    await card.getByText('Compare', { exact: false }).first().click()
  }
}

test('a shopper ticks three phones, looks around, and compares them', async ({
  page,
  look,
  browser,
}) => {
  await page.goto(phones())
  await expect(bar(page)).toBeHidden()
  await tick(page, 'Pocket 3')
  await expect(bar(page)).toContainText('One product chosen')
  await expect(compare(page)).toBeHidden()
  await tick(page, 'Pocket 1', 'Pocket 2')
  await expect(bar(page)).toContainText('3 products chosen')
  await expect(bar(page)).toBeInViewport({ ratio: 1 })
  await look()
  // The bar ends where the footer begins, so it never covers a link there.
  await page.getByRole('contentinfo').getByRole('link').last().click({ trial: true })

  await page
    .getByRole('link', { name: `Pocket 2 ${own}` })
    .first()
    .click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Pocket 2 ${own}`)
  await expect(box(page, 'Pocket 2')).toBeChecked()
  await expect(bar(page)).toContainText('3 products chosen')
  await look()
  await page.goto('/about')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(bar(page)).toBeHidden()
  await page.goto(phones())
  await expect(box(page, 'Pocket 1')).toBeChecked()
  await expect(box(page, 'Pocket 4')).not.toBeChecked()

  await compare(page).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Compare products')
  await expect(page).toHaveURL(comparisonOf(3, 1, 2))
  await expect(page).toHaveTitle(`Compare products | ${SHOP_NAME}`)
  await expect(names(page)).toHaveText([/Pocket 3/, /Pocket 1/, /Pocket 2/])
  expect(await valuesIn(page, 'Size Different')).toEqual(['6.3 inches', '6.1 inches', '6.2 inches'])
  expect(await valuesIn(page, 'Refresh rate')).toEqual(['120 Hz', '120 Hz', '120 Hz'])
  // Nobody knows whether the second one differs.
  expect(await valuesIn(page, 'Waterproof')).toEqual(['Yes', 'Yes', 'Not specified'])
  const colours = await valuesIn(page, 'Colour Different')
  expect(colours.map((each) => each.split('\n'))).toEqual([
    ['Black', 'Green, matte'],
    ['Black'],
    ['Black', 'Green, matte'],
  ])
  await expect(page.getByRole('rowheader', { name: 'Size of the box' })).toHaveCount(0)
  await look()

  // A friend gets the address, and can go on from there.
  const friend = await browser.newPage()
  await friend.goto(page.url())
  await expect(names(friend)).toHaveCount(3)
  await friend.getByRole('link', { name: `Add another one from Phones ${own}` }).click()
  await expect(bar(friend)).toContainText('3 products chosen')
  await expect(box(friend, 'Pocket 3')).toBeChecked()
  await friend.close()

  await page.getByRole('link', { name: `Remove Pocket 1 ${own}` }).click()
  await expect(names(page)).toHaveText([/Pocket 3/, /Pocket 2/])
  await look()
  // Taking one away is no page of its own, so one step leads back to the list.
  await page.goBack()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Phones ${own}`)
  await expect(bar(page)).toContainText('2 products chosen')
  await expect(box(page, 'Pocket 1')).not.toBeChecked()
})

test('on a small phone the names of the rows stay, and the products move', async ({
  page,
  look,
}) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await page.goto(comparisonOf(1, 2, 3, 4))
  const name = page.getByRole('rowheader', { name: 'Price Different' })
  const before = (await name.boundingBox())!
  const price = row(page, 'Price Different').getByRole('cell').last()
  await expect(price).not.toBeInViewport()
  await look()

  await names(page).last().getByRole('link').focus()

  await expect(price).toBeInViewport({ ratio: 1 })
  const after = (await name.boundingBox())!
  expect(after.x).toBe(before.x)
  // What moved is behind it, and nobody sees two texts in one place.
  await name.click({ trial: true })
  await look()
})

test('what does not fit changes nothing, and somebody reads why', async ({ page, look }) => {
  await page.goto(phones())
  await tick(page, 'Pocket 1', 'Pocket 2', 'Pocket 3', 'Pocket 4', 'Pocket 5')
  await expect(bar(page)).toContainText(
    `No more than 4 products fit side by side. Untick another one to add Pocket 5 ${own}.`,
  )
  await expect(box(page, 'Pocket 5')).not.toBeChecked()
  await look()

  await page.goto(`/c/cables-${own}`)
  await expect(bar(page)).toContainText('4 products chosen')
  await tick(page, 'Cable')
  await expect(bar(page)).toContainText(`you chose from Phones ${own}`)
  await expect(box(page, 'Cable')).not.toBeChecked()
  await look()

  await bar(page).getByRole('button', { name: 'Clear' }).click()
  await expect(bar(page)).toBeHidden()
  await tick(page, 'Cable')
  await expect(bar(page)).toContainText('One product chosen')
})

test('the keyboard is enough, and the bar never hides where it is', async ({
  page,
  browserName,
}) => {
  await page.goto(phones())
  // Three are chosen from the start, so the bar is there on the whole way.
  await tick(page, 'Pocket 5', 'Pocket 4')
  for (const name of ['Pocket 3', 'Pocket 2']) {
    await goByKeyboard(box(page, name), browserName)
    await page.keyboard.press('Space')
    await expect(box(page, name)).toBeChecked()
  }
  await goByKeyboard(compare(page), browserName)
  await page.keyboard.press('Enter')

  await expect(names(page)).toHaveCount(4)
  // The way goes on from the bottom of the page, and this link leads to its content.
  await page.getByRole('link', { name: 'Skip to content' }).press('Enter')
  await goByKeyboard(page.getByRole('link', { name: `Remove Pocket 2 ${own}` }), browserName)
  await page.keyboard.press('Enter')
  await expect(names(page)).toHaveCount(3)
})

// Safari plans to move the page, and drops the plan when the page moves before that, such as by a card that rises (#385).
test('the bar never hides where the keyboard is when the page moves at the same moment', async ({
  page,
  browserName,
}) => {
  await page.goto(phones())
  await tick(page, 'Pocket 5', 'Pocket 4')
  await page.evaluate(() => {
    document.addEventListener('focusin', () => setTimeout(() => window.scrollBy(0, 2), 0))
  })

  await goByKeyboard(box(page, 'Pocket 3'), browserName)
  await goByKeyboard(box(page, 'Pocket 2'), browserName)
})

test('an address of last month says what is gone', async ({ page, look }) => {
  await page.goto(comparisonOf(1, 2, 6))
  await expect(names(page)).toHaveCount(3)
  await leaving.stopSelling()
  await page.reload()
  await expect(names(page)).toHaveCount(2)
  await expect(page.getByText('One product of this address is not on sale any more')).toBeVisible()
  await look()

  await page.goto(`/compare?product=${slug(1)}&product=zorvex-${own}-cable-${own}`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'These products cannot be compared',
  )
  await look()
  await page.goto('/compare')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Nothing to compare yet')
})

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })

  test('nobody is asked to tick what does nothing, and the address works', async ({ page }) => {
    await page.goto(phones())
    await expect(page.getByRole('article').first()).toBeVisible()
    await expect(page.getByRole('article').getByRole('checkbox')).toHaveCount(0)

    await page.goto(comparisonOf(1, 2))
    await expect(names(page)).toHaveCount(2)
    await page.getByRole('link', { name: `Remove Pocket 1 ${own}` }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('One more is needed')
  })
})
