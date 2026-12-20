import type { NextConfig } from 'next'

const config: NextConfig = {
  // A link to an address that does not exist fails the type check.
  typedRoutes: true,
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
