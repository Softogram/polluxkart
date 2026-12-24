import { fileURLToPath } from 'node:url'
import { defineConfig, devices } from '@playwright/test'

/** It writes down how each try of a test ended, for the one second try (e2e/second-try.ts). */
export const SECOND_TRY_REPORTER = fileURLToPath(
  new URL('e2e/second-try-reporter.ts', import.meta.url),
)

/** Files that run in a project of their own, apart from the three devices. */
const APART = ['speed.spec.ts', 'second-try.spec.ts']

/** The whole shop in real browsers. `make ci-e2e` starts it, or use your own shop of `make up`. */
export default defineConfig({
  testDir: 'e2e',
  forbidOnly: true,
  // A test that passes only sometimes is a mistake in the test or in the shop. Repair it. The one second try is
  // for a test during which Chrome dropped a request because the network of this computer changed, and
  // e2e/second-try.ts refuses it to every other failure (#370).
  retries: 1,
  // One browser at a time: it keeps a laptop cool, and the measurements of speed honest.
  workers: 1,
  reporter: [['list'], [SECOND_TRY_REPORTER]],
  use: {
    baseURL: process.env.POLLUXKART_SHOP ?? 'https://localhost:8443',
    // The shop on your own computer signs its certificate itself.
    ignoreHTTPSErrors: true,
    // Every step of a test that failed, with the page as it was. The output says how to open it.
    // Without the film strip: it makes WebKit slower with every test, up to 30 times after forty of them.
    trace: { mode: 'retain-on-failure', screenshots: false },
  },
  projects: [
    { name: 'phone', use: devices['Galaxy S24'], testIgnore: APART },
    { name: 'iphone', use: devices['iPhone 15'], testIgnore: APART },
    {
      name: 'laptop',
      use: { ...devices['Desktop Chrome'], viewport: { width: 1366, height: 768 } },
      testIgnore: APART,
    },
    // Lighthouse brings its own phone.
    { name: 'speed', testMatch: 'speed.spec.ts' },
    // It runs the tests of e2e/tries/ in a browser of their own, so it needs none.
    { name: 'second try', testMatch: 'second-try.spec.ts' },
  ],
})
