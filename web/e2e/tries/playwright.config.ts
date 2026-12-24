import { defineConfig } from '@playwright/test'
import shop, { SECOND_TRY_REPORTER } from '../../playwright.config'

/**
 * The tries that e2e/second-try.spec.ts runs, with the settings of the shop's own tests and the laptop's Chrome.
 * Each fails its first try in another way, and the report says which got a second one.
 */
const laptop = shop.projects!.find(({ name }) => name === 'laptop')!

export default defineConfig({
  ...shop,
  testDir: '.',
  testMatch: '*.try.ts',
  outputDir: process.env.POLLUXKART_TRIES_OUTPUT,
  reporter: [['json', { outputFile: process.env.POLLUXKART_TRIES_REPORT }], [SECOND_TRY_REPORTER]],
  projects: [{ ...laptop, testIgnore: [] }],
})
