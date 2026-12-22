import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import config from '../next.config'

// One image for staging and production (#86). Next.js copies into the code for browsers, when it builds,
// every value whose name begins with NEXT_PUBLIC_ and everything under env in next.config.ts. The image
// would then hold one place's address or key, and the other place would get it too.
const WEB = join(import.meta.dirname, '..')

function filesIn(folder: string): string[] {
  return readdirSync(join(WEB, folder), { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => join(entry.parentPath, entry.name))
}

describe('nothing of staging or production is baked into the image', () => {
  it('reads no setting that Next.js copies in when it builds', () => {
    const baking = [...filesIn('src'), join(WEB, 'next.config.ts'), join(WEB, 'keys.mjs')].filter(
      (file) => readFileSync(file, 'utf8').includes('NEXT_PUBLIC_'),
    )
    expect(baking).toEqual([])
  })

  it('gives Next.js no settings to copy in', () => {
    expect(config.env).toBeUndefined()
  })

  it('builds the server with only the files that it needs', () => {
    expect(config.output).toBe('standalone')
  })

  it('has no setting in its Dockerfile but those that are the same everywhere', () => {
    const dockerfile = readFileSync(join(WEB, 'Dockerfile'), 'utf8')
    expect(dockerfile).not.toMatch(/^\s*ARG\b/m)
    const settings = [...dockerfile.matchAll(/^\s*ENV\s+([A-Z_]+)=/gm)].map((found) => found[1])
    expect(settings.sort()).toEqual([
      'HOSTNAME',
      'NEXT_TELEMETRY_DISABLED',
      'NEXT_TELEMETRY_DISABLED',
      'NODE_ENV',
      'PORT',
    ])
  })
})
