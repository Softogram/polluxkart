import { execFileSync, spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { readFileSync } from 'node:fs'
import { createServer, type IncomingHttpHeaders, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { afterAll, beforeAll, describe, expect, it, onTestFinished } from 'vitest'

const NEXT = 'node_modules/next/dist/bin/next'
const env = { ...process.env, NEXT_TELEMETRY_DISABLED: '1' }

let api: Server
let received: IncomingHttpHeaders[] = []
let website: ChildProcess
let shop: string

beforeAll(async () => {
  // Nothing listens on port 1, so a build that needs the API fails.
  execFileSync(process.execPath, [NEXT, 'build'], {
    env: { ...env, API_INTERNAL_URL: 'http://127.0.0.1:1' },
    stdio: 'pipe',
  })
  api = createServer((request, response) => {
    received.push(request.headers)
    if (request.headers.cookie === 'session=old') {
      const problem = { code: 'unauthenticated', status: 401, requestId: 'r', title: '', type: '' }
      response.writeHead(401, { 'Content-Type': 'application/problem+json' })
      response.end(JSON.stringify(problem))
      return
    }
    response.setHeader('Content-Type', 'application/json').end('{"status":"UP"}')
  })
  await once(api.listen(0, '127.0.0.1'), 'listening')
  website = startWebsite(`http://127.0.0.1:${(api.address() as AddressInfo).port}`)
  shop = await addressOf(website)
}, 120_000)

afterAll(async () => {
  website.kill()
  await once(website, 'exit')
  api.close()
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
      const answer = await fetch(shop + path)

      expect(answer.status).toBe(404)
      const html = await answer.text()
      expect(html).toContain('We could not find this page')
      expect(html).toMatch(/<meta name="robots" content="noindex"/)
    },
  )

  it('keeps a place for refreshing cached pages, which does nothing yet', async () => {
    const answer = await fetch(`${shop}/internal/revalidate`, { method: 'POST' })

    expect(answer.status).toBe(501)
  })
})

describe('the look of the website', () => {
  it('brings its own fonts, so no visitor is sent to Google', async () => {
    const html = await (await fetch(shop)).text()
    const addresses = [...html.matchAll(/href="([^"]+\.css[^"]*)"/g)].map(([, path]) => shop + path)
    const styles = await Promise.all(addresses.map(async (a) => (await fetch(a)).text()))
    const css = styles.join('')

    expect(css).toMatch(/@font-face\s*\{[^}]*Inter/)
    expect(css).toMatch(/@font-face\s*\{[^}]*Space Grotesk/)
    expect(css).toMatch(/body\s*\{[^}]*font-family:\s*var\(--font-inter\)/)
    expect(html + css).not.toMatch(/fonts\.(googleapis|gstatic)\.com/)
  })

  it('has the first version\'s icon, and one that iPhones can show', async () => {
    const html = await (await fetch(shop)).text()
    const addressOfIcon = (rel: string) => new RegExp(`rel="${rel}" href="([^"]+)"`).exec(html)![1]!
    const first = readFileSync('../legacy/frontend/public/favicon.svg', 'utf8')

    expect(await (await fetch(shop + addressOfIcon('icon'))).text()).toBe(first)
    const forPhones = await fetch(shop + addressOfIcon('apple-touch-icon'))
    expect(forPhones.headers.get('content-type')).toBe('image/png')
  })

  it('has light colours only', async () => {
    const html = await (await fetch(shop)).text()

    expect(/<html[^>]*class="([^"]*)"/.exec(html)?.[1]?.split(' ')).not.toContain('dark')
  })
})

describe('a page that asks the API', () => {
  it('asks on behalf of the visitor who opened it', async () => {
    received = []

    const html = await (await fetch(`${shop}/account`, { headers: { Cookie: 'a=1' } })).text()

    expect(html).toContain('UP')
    expect(received).toEqual([
      expect.objectContaining({ cookie: 'a=1', 'x-request-id': expect.any(String) as string }),
    ])
  })

  it('sends a visitor who is signed out to the sign-in page, and back', async () => {
    const headers = { Cookie: 'session=old' }

    const answer = await fetch(`${shop}/account`, { headers, redirect: 'manual' })

    expect(answer.status).toBe(307)
    expect(answer.headers.get('location')).toBe('/login?next=%2Faccount')
  })

  it('says so when the API is gone, and shows nothing made up', async () => {
    api.closeAllConnections()
    await new Promise((closed) => api.close(closed))

    const html = await (await fetch(`${shop}/account`)).text()

    expect(html).toContain('PolluxKart is not available for a moment.')
    expect(html).toMatch(/Reference: .*[0-9a-f-]{36}/)
    expect(html).not.toContain('API says')
    expect((await fetch(shop)).status).toBe(200)
  })
})

it.each(['', 'api:8080'])('does not start when the address of the API is "%s"', async (address) => {
  const program = startWebsite(address)
  onTestFinished(() => void program.kill())
  let printed = ''
  program.stderr!.on('data', (part) => (printed += part))

  const [exitCode] = (await once(program, 'close')) as [number]

  expect(exitCode).toBe(1)
  expect(printed).toContain('API_INTERNAL_URL is missing')
})

function startWebsite(apiAddress: string): ChildProcess {
  return spawn(process.execPath, [NEXT, 'start', '-H', '127.0.0.1', '-p', '0'], {
    env: { ...env, API_INTERNAL_URL: apiAddress },
  })
}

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
