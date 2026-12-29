import AxeBuilder from '@axe-core/playwright'
import { expect, type Page } from '@playwright/test'
import { SHOP_NAME_IN_COLOURS } from '@/lib/shop'
import { test as tried } from './second-try'

export { expect }

/**
 * Every test gets its page from here, so that whatever it opens is looked at when it ends.
 * A test that goes through several pages calls `look` on each of them.
 * It gets a second try only when the network of this computer changed during the first (`./second-try`).
 */
export const test = tried.extend<{ look: () => Promise<void>; expectedErrors: RegExp[] }>({
  /** What the browser may complain about in this test, such as the 404 of a page that is not there. */
  expectedErrors: [[], { option: true }],
  look: [
    async ({ page, expectedErrors, javaScriptEnabled }, run) => {
      const errors = errorsOf(page)
      const look = async () => expect(await problemsOf(page)).toEqual([])
      await run(look)
      // First, because an error here is often the reason for what is wrong with the page.
      expect(errors.filter((error) => !expectedErrors.some((known) => known.test(error)))).toEqual(
        [],
      )
      // What looks is a script too. The page is the same one, so the other tests look at it.
      if (javaScriptEnabled) await look()
    },
    { auto: true },
  ],
})

/** Everything that goes wrong in the browser, also what our policy for scripts stopped. */
export function errorsOf(page: Page): string[] {
  const errors: string[] = []
  page.on('pageerror', (error) => errors.push(error.message))
  page.on('console', (message) => {
    if (message.type() === 'error') errors.push(message.text())
  })
  return errors
}

/** What makes the page hard to use as it stands now. */
export async function problemsOf(page: Page): Promise<string[]> {
  await page.waitForLoadState()
  // The mouse stays where it clicked last, and a button that comes to lie there gets its hover colour.
  await page.mouse.move(0, 0)
  await page.evaluate(untilNothingMoves)
  return [...(await barriersOn(page)), ...(await page.evaluate(awkwardForAThumb))]
}

/** A button that fades into its colour has a wrong one for a moment. What turns for ever is not waited for. */
async function untilNothingMoves(): Promise<void> {
  const ending = document
    .getAnimations()
    .filter((animation) => animation.effect?.getComputedTiming().endTime !== Infinity)
  await Promise.allSettled(ending.map((animation) => animation.finished))
}

/**
 * axe, a program that looks for what shuts out people with a disability. Every faint pair counts (#407), but for the
 * teal half of the shop's name in the logo: WCAG does not ask contrast of a logo.
 */
async function barriersOn(page: Page): Promise<string[]> {
  const { violations } = await new AxeBuilder({ page }).analyze()
  return violations.flatMap(({ id, help, nodes }) =>
    nodes
      .filter(({ html }) => !(id === 'color-contrast' && html === TEAL_OF_THE_NAME))
      .map(({ target }) => `${id}: ${help} (${target.join(' ')})`),
  )
}

const TEAL_OF_THE_NAME = `<span class="text-primary">${SHOP_NAME_IN_COLOURS[1]}</span>`

/** Runs inside the page, so it cannot use anything from outside. */
function awkwardForAThumb(): string[] {
  const problems: string[] = []
  const { scrollWidth, clientWidth } = document.documentElement
  if (scrollWidth > clientWidth)
    problems.push(`the page is ${scrollWidth - clientWidth}px too wide`)

  for (const element of document.querySelectorAll('a[href], button, input, select, textarea')) {
    // Whoever presses the label of a box ticks it too, so the whole label is what a thumb must hit.
    const label = element.matches('[type=checkbox], [type=radio]') ? element.closest('label') : null
    const target = label ?? element
    const { width, height } = target.getBoundingClientRect()
    const hidden = !element.checkVisibility({ visibilityProperty: true }) || width * height <= 1
    // A link inside a sentence is as high as the sentence.
    const inText = getComputedStyle(element).display === 'inline'
    if (!hidden && !inText && (width < 43.5 || height < 43.5)) {
      const name = target.textContent.trim() || target.getAttribute('aria-label') || target.tagName
      problems.push(`"${name}" is ${Math.round(width)} by ${Math.round(height)}px, and needs 44`)
    }
  }
  return problems
}
