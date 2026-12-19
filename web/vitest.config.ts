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
    // The address of the stand-in for the API, see src/test/api.ts.
    env: { API_INTERNAL_URL: 'http://api:8080' },
  },
})
