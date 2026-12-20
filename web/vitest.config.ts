import { defineConfig } from 'vitest/config'

export default defineConfig({
  resolve: {
    alias: {
      '@': new URL('./src', import.meta.url).pathname,
      // It throws wherever a browser could get hold of server code. Tests run on the server.
      'server-only': new URL('./node_modules/server-only/empty.js', import.meta.url).pathname,
    },
  },
  test: {
    // The tests in e2e/ need the whole shop and a browser, see playwright.config.ts.
    include: ['{src,tests}/**/*.test.{ts,tsx}'],
    // The address of the stand-in for the API, see src/test/api.ts.
    env: { API_INTERNAL_URL: 'http://api:8080' },
  },
})
