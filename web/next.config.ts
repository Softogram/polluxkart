import type { NextConfig } from 'next'

const config: NextConfig = {
  // A link to an address that does not exist fails the type check.
  typedRoutes: true,
  poweredByHeader: false,
  // next build also writes the server with only the files that it needs, into .next/standalone. The
  // image holds that, a third of everything (#86). next start still works, and the tests use it.
  output: 'standalone',
  // Next to each file for browsers lies a map from its short code to ours. Sentry fetches it, and a report of an
  // error then names our own lines (#178). A shopper's browser never loads one, and the code is public anyway.
  productionBrowserSourceMaps: true,
  // Every visitor gets the title together with the page. Otherwise it comes a moment later, and the
  // browser's tab had no name for 0.2 seconds after about 2 of 100 saves.
  htmlLimitedBots: /.*/,
  // The same rules as for the API's answers. The policy for scripts is in src/proxy.ts.
  headers: () => [
    {
      source: '/:path*',
      headers: [
        { key: 'X-Content-Type-Options', value: 'nosniff' },
        { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
        // Browsers ignore it without HTTPS, so it does no harm on a developer's machine.
        { key: 'Strict-Transport-Security', value: 'max-age=2592000' },
      ],
    },
    {
      // Pages of one visitor, and lists that exist in endless versions. Search engines skip them.
      source:
        '/:page(login|register|verify-email|forgot-password|reset-password|account|cart|checkout|orders|search|compare|admin)/:below*',
      headers: [{ key: 'X-Robots-Tag', value: 'noindex' }],
    },
  ],
  // This repository has its own instructions for coding agents, so Next.js writes none into it.
  agentRules: false,
  experimental: {
    agentUpgrade: false,
    // Answers of the API are kept in memory only (at most 50 MB). A restart begins afresh, and made-up
    // addresses cannot fill the disk.
    isrFlushToDisk: false,
  },
}

export default config
