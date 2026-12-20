import type { NextConfig } from 'next'

const config: NextConfig = {
  // A link to an address that does not exist fails the type check.
  typedRoutes: true,
  // This repository has its own instructions for coding agents, so Next.js writes none into it.
  agentRules: false,
  experimental: { agentUpgrade: false },
}

export default config
