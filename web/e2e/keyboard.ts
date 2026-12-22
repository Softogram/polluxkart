import { expect, type Locator } from '@playwright/test'

/**
 * Goes there from where the focus is now, with the key that leads from one link or field to the next. Nothing
 * on the way may be hidden behind something that stays in its place, such as a button at the bottom.
 */
export async function goByKeyboard(wanted: Locator, browserName: string) {
  const page = wanted.page()
  // Safari goes to a link or a box with this key only, unless somebody changes its settings.
  const next = browserName === 'webkit' ? 'Alt+Tab' : 'Tab'
  for (let press = 0; press < 40; press++) {
    if (await wanted.evaluate((one) => one === document.activeElement)) return
    await page.keyboard.press(next)
    expect(await page.evaluate(whatCoversTheFocus)).toBeNull()
  }
  throw new Error('the key never came there')
}

/** What stands over the middle of what has the focus, or null. Runs inside the page: `page.evaluate(...)`. */
export function whatCoversTheFocus(): string | null {
  const focused = document.activeElement!
  if (focused === document.body) return null
  const { left, top, width, height } = focused.getBoundingClientRect()
  const seen = document.elementFromPoint(left + width / 2, top + height / 2)
  return seen === null || focused.contains(seen) || seen.contains(focused) ? null : seen.outerHTML
}
