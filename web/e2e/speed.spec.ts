import { createServer } from 'node:net'
import { once } from 'node:events'
import type { AddressInfo } from 'node:net'
import { chromium, expect, test } from '@playwright/test'
import lighthouse, { type Result } from 'lighthouse'
import { computeMedianRun } from 'lighthouse/core/lib/median-run.js'
import { becomeAdmin } from './authenticator'
import { ownLetters, sell } from './shelf'

/**
 * Lighthouse is Google's program that measures a page as a phone on a slow connection would see it.
 * Raising one of these numbers needs a dated decision of the owner.
 */
const LIMITS = {
  'largest-contentful-paint': 2500,
  'cumulative-layout-shift': 0.1,
  'total-blocking-time': 200,
}

/** How many products the front page shows. */
const NEWEST = 12

/** A page with nothing on it is always fast. */
test.beforeAll(async ({ browser }) => {
  test.setTimeout(180_000)
  const admin = await browser.newPage()
  const answer = await admin.request.get(`/api/v1/products?size=${NEWEST}`)
  const { items } = (await answer.json()) as { items: object[] }
  if (items.length < NEWEST) {
    await becomeAdmin(admin)
    for (let missing = NEWEST - items.length; missing > 0; missing--) {
      const own = ownLetters()
      await sell(admin, {
        name: `Pocket ${own}`,
        modelNumber: `PK-${own}`,
        category: `Kind ${own}`,
        brand: `Brand ${own}`,
        pricePaise: 999_900,
      })
    }
  }
  await expect(async () => {
    await admin.goto('/')
    expect(await admin.getByRole('article').count()).toBe(NEWEST)
  }).toPass()
  await admin.close()
})

for (const address of ['/']) {
  test(`${address} is fast, and ready for search engines`, async ({ baseURL }) => {
    test.setTimeout(180_000)
    const port = await freePort()
    const browser = await chromium.launch({
      args: [`--remote-debugging-port=${port}`, '--ignore-certificate-errors'],
    })
    const runs: Result[] = []
    try {
      // One run can be unlucky, so the middle one of three counts.
      for (let run = 0; run < 3; run++) {
        const answer = await lighthouse(baseURL + address, {
          port,
          logLevel: 'error',
          onlyCategories: ['performance', 'seo'],
          // Only the real shop lets search engines in. tests/addresses.test.ts looks at that.
          skipAudits: ['is-crawlable'],
        })
        runs.push(answer!.lhr)
      }
    } finally {
      await browser.close()
    }

    const { categories, audits } = computeMedianRun(runs)
    expect.soft(categories.performance!.score).toBeGreaterThanOrEqual(0.9)
    // Nothing here means the full 100.
    const missing = categories
      .seo!.auditRefs.map(({ id }) => audits[id]!)
      .filter(({ score }) => score !== null && score < 1)
    expect.soft(missing.map(({ title }) => title)).toEqual([])
    for (const [name, limit] of Object.entries(LIMITS)) {
      expect.soft(audits[name]!.numericValue, name).toBeLessThanOrEqual(limit)
    }
  })
}

async function freePort(): Promise<number> {
  const probe = createServer().listen(0, '127.0.0.1')
  await once(probe, 'listening')
  const { port } = probe.address() as AddressInfo
  await new Promise((closed) => probe.close(closed))
  return port
}
