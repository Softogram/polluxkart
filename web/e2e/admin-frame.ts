import type { Locator, Page } from '@playwright/test'
import { expect } from './shop'
import { isBesideThePage } from './filters'
import { goByKeyboard } from './keyboard'

/*
 * The frame of the admin area (#424): on a laptop its menu stands at the left; on a phone it stands behind the
 * button "Admin menu" of the bar at the top, and the fields of a search that are not needed every time stand behind
 * a button of their own, such as "Filters".
 */

/** The admin's menu, in sight: opened first on a phone. */
export async function adminMenu(page: Page): Promise<Locator> {
  if (!isBesideThePage(page)) await page.getByRole('button', { name: 'Admin menu' }).click()
  const menu = page.getByRole('navigation', { name: 'Admin' })
  await expect(menu).toBeVisible()
  return menu
}

/** An area's link in the menu, by its name, which a number in a pill may follow, such as "Orders, 3 to pack". */
export const areaLink = (menu: Locator, name: string) =>
  menu.getByRole('link', { name: new RegExp(`^${name}(, .*)?$`) })

/** Opens an area of admin from its menu, as an admin does. */
export async function openArea(page: Page, name: string) {
  await areaLink(await adminMenu(page), name).click()
}

/** The same with the keyboard alone: on a phone, the button of the menu first. */
export async function openAreaByKeyboard(page: Page, name: string, browserName: string) {
  if (!isBesideThePage(page)) {
    await goByKeyboard(page.getByRole('button', { name: 'Admin menu' }), browserName)
    await page.keyboard.press('Enter')
  }
  await goByKeyboard(areaLink(page.getByRole('navigation', { name: 'Admin' }), name), browserName)
  await page.keyboard.press('Enter')
}

/** Brings the fields behind a button such as "Filters" or "Days" in sight: on a laptop they are already. */
export async function showFields(page: Page, button: string) {
  if (!isBesideThePage(page))
    await page.getByRole('button', { name: new RegExp(`^${button}( \\(\\d+\\))?$`) }).click()
}

/** Sends the search after `showFields`: "Search" on a laptop, and on a phone the button at the end of the panel. */
export async function sendSearch(page: Page, onAPhone: string) {
  await page
    .getByRole('main')
    .getByRole('button', { name: isBesideThePage(page) ? 'Search' : onAPhone })
    .click()
}

/** Each order or invoice of a list: a row of the table on a laptop, a card on a phone. */
export const listed = (main: Locator, name: string | RegExp) =>
  isBesideThePage(main.page())
    ? main
        .getByRole('table', { name })
        .getByRole('row')
        .filter({ has: main.page().getByRole('cell') })
    : main.getByRole('list', { name }).getByRole('listitem')
