import { appendFileSync, existsSync, mkdirSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { test as base, type BrowserContext, type TestInfo } from '@playwright/test'
import { isANetworkChange, notesOf } from './network-change'

export { expect } from '@playwright/test'

/** What the second try of a test reads when its first failed for any other reason. */
export const NO_SECOND_TRY =
  'No second try: the first failed, and Chrome dropped no request during it because the network of this ' +
  'computer changed. Only that gets a second try (#370), so find out why the first failed.'

/**
 * Every browser test starts here, through `test` of `./shop` or, without a page of its own, this one.
 * `retries` in playwright.config.ts allows a second try of a test that failed. This lets it run only when Chrome
 * dropped a request because the network of this computer changed during the first (#370). Any other failure
 * fails at once, so a test that passes only sometimes still shows. ./second-try-reporter.ts writes down how each
 * try ended.
 */
export const test = base.extend<{ secondTry: void }>({
  // Every page of the worker's browser is watched: the test's own, those of `beforeAll`, a second person's.
  browser: [
    async ({ browser }, run) => {
      browser.on('context', watchForNetworkChanges)
      await run(browser)
      browser.off('context', watchForNetworkChanges)
    },
    { scope: 'worker' },
  ],
  // Playwright sets this up after the `beforeAll` hooks, and before `beforeEach` and the test.
  secondTry: [
    async ({}, run, testInfo) => {
      if (testInfo.retry > 0) console.log(whySecond(testInfo))
      await run()
    },
    { auto: true },
  ],
})

/** Why this second try may run, or an error that says why not. */
function whySecond(testInfo: TestInfo): string {
  const first = notesOf(testInfo.project.outputDir, testInfo.testId, testInfo.retry - 1)
  // It did not run then, because the `beforeAll` of its group failed. That failure is judged on the test that
  // ran it, so a second try of this one hides nothing.
  if (textOf(first.ended) === 'skipped')
    return 'This test did not run in its first try, because a setup of its group failed there.'
  const dropped = textOf(first.dropped).split('\n').filter(Boolean)
  if (dropped.length === 0) throw new Error(NO_SECOND_TRY)
  return (
    `A second try, because Chrome dropped ${dropped.join(', ')} when the network of this computer ` +
    'changed during the first (#370).'
  )
}

const textOf = (file: string) => (existsSync(file) ? readFileSync(file, 'utf8') : '')

/** Notes each request of this browser context that Chrome drops because the network of this computer changed. */
export function watchForNetworkChanges(context: BrowserContext) {
  context.on('requestfailed', (request) => {
    if (isANetworkChange(request.failure()?.errorText)) noteNetworkChange([request.url()])
  })
}

/**
 * Notes for the test that runs now that Chrome dropped these requests because the network of this computer
 * changed, so that its second try may run. In `beforeAll`, the test that runs now is the first of the group, the
 * one that fails when the setup does. A change between two tests fails none, so it is not noted.
 */
export function noteNetworkChange(addresses: readonly string[]) {
  const testInfo = runningTest()
  if (addresses.length === 0 || !testInfo) return
  const { dropped } = notesOf(testInfo.project.outputDir, testInfo.testId, testInfo.retry)
  mkdirSync(path.dirname(dropped), { recursive: true })
  appendFileSync(dropped, addresses.map((address) => `${address}\n`).join(''))
  testInfo.annotations.push({ type: 'network changed', description: addresses.join(' ') })
}

function runningTest(): TestInfo | undefined {
  try {
    return base.info()
  } catch {
    return undefined
  }
}
