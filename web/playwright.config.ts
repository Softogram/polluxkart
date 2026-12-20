import { defineConfig, devices } from '@playwright/test'

/** The whole shop in real browsers. `make ci-e2e` starts it, or use your own shop of `make up`. */
export default defineConfig({
  testDir: 'e2e',
  forbidOnly: true,
  // A test that passes only sometimes is a mistake in the test or in the shop. Repair it.
  retries: 0,
  // One browser at a time: it keeps a laptop cool, and the measurements of speed honest.
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: process.env.POLLUXKART_SHOP ?? 'https://localhost:8443',
    // The shop on your own computer signs its certificate itself.
    ignoreHTTPSErrors: true,
    // Every step of a test that failed, with the page as it was. The output says how to open it.
    // Without the film strip: it makes WebKit slower with every test, up to 30 times after forty of them.
    trace: { mode: 'retain-on-failure', screenshots: false },
  },
  projects: [
    { name: 'phone', use: devices['Galaxy S24'], testIgnore: 'speed.spec.ts' },
    { name: 'iphone', use: devices['iPhone 15'], testIgnore: 'speed.spec.ts' },
    {
      name: 'laptop',
      use: { ...devices['Desktop Chrome'], viewport: { width: 1366, height: 768 } },
      testIgnore: 'speed.spec.ts',
    },
    // Lighthouse brings its own phone.
    { name: 'speed', testMatch: 'speed.spec.ts' },
  ],
})
