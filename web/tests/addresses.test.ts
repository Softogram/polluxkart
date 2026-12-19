import { execFileSync, spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { afterAll, beforeAll, describe, expect, it } from 'vitest'

const NEXT = 'node_modules/next/dist/bin/next'
// Nothing listens there, so a build that needs the API fails.
const env = { ...process.env, API_INTERNAL_URL: 'http://127.0.0.1:1', NEXT_TELEMETRY_DISABLED: '1' }

let server: ChildProcess
let shop: string

beforeAll(async () => {
  execFileSync(process.execPath, [NEXT, 'build'], { env, stdio: 'pipe' })
  server = spawn(process.execPath, [NEXT, 'start', '-H', '127.0.0.1', '-p', '0'], { env })
  shop = await addressOf(server)
}, 120_000)

afterAll(async () => {
  server.kill()
  await once(server, 'exit')
})

describe('the addresses of the website', () => {
  it.each([
    ['/', 'PolluxKart'],
    ['/login', 'Sign in'],
    ['/account', 'My account'],
    ['/about', 'About PolluxKart'],
    ['/admin', 'Admin'],
  ])('%s answers with a page built on the server', async (path, heading) => {
    const answer = await fetch(shop + path)

    expect(answer.status).toBe(200)
    const html = await answer.text()
    expect(html).toContain(`<h1>${heading}</h1>`)
    expect(html).toMatch(/<html[^>]* lang="en-IN"/)
  })

  it.each(['/nothing-here', '/p/a-phone', '/store', '/product/65a1b2c3'])(
    '%s is not found, and says so to search engines too',
    async (path) => {
      expect((await fetch(shop + path)).status).toBe(404)
    },
  )

  it('keeps a place for refreshing cached pages, which does nothing yet', async () => {
    const answer = await fetch(`${shop}/internal/revalidate`, { method: 'POST' })

    expect(answer.status).toBe(501)
  })
})

/** Next.js chooses a free port and prints it. */
async function addressOf(program: ChildProcess): Promise<string> {
  let printed = ''
  for await (const part of program.stdout!) {
    printed += part
    const address = /http:\/\/127\.0\.0\.1:\d+/.exec(printed)
    if (address) return address[0]
  }
  throw new Error(`the website did not start: ${printed}`)
}
