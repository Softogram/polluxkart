import { createServer } from 'node:net'
import { once } from 'node:events'
import type { AddressInfo } from 'node:net'
import { chromium, type Page } from '@playwright/test'
import lighthouse, { type Result } from 'lighthouse'
import { computeMedianRun } from 'lighthouse/core/lib/median-run.js'
import { becomeAdmin } from './authenticator'
import { droppedIn } from './network-change'
import { expect, noteNetworkChange, test } from './second-try'
import { add, fillEarbuds, sell } from './shelf'

/**
 * Lighthouse is Google's program that measures a page as a phone on a slow connection would see it.
 * Raising one of these numbers needs a dated decision of the owner.
 */
const LIMITS = {
  'largest-contentful-paint': 2500,
  'cumulative-layout-shift': 0.1,
  'total-blocking-time': 200,
}

/** As many as a page of a category shows. The front page shows fewer. */
const MANY = 24

let own = ''

/** A page with nothing on it is always fast. */
test.beforeAll(async ({ browser }) => {
  test.setTimeout(180_000)
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  ;({ own } = await fillEarbuds(admin, MANY))
  await sellOneWithMuchToRead(admin)
  for (const [address, products] of [
    ['/', 12],
    [`/c/earbuds-${own}`, MANY],
    [`/brands/zorvex-${own}`, MANY / 2],
  ] as const) {
    await expect(async () => {
      await admin.goto(address)
      expect(await admin.getByRole('article').count()).toBe(products)
    }).toPass()
  }
  await admin.close()
})

async function sellOneWithMuchToRead(admin: Page) {
  const category = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  const field = (label: string, more: object = {}) =>
    add(admin, `categories/${category.id}/fields`, {
      ...{ kind: 'TEXT', label, group: 'General', unit: null, choices: [] },
      ...{ filterable: false, comparable: true, variant: false, ...more },
    })
  const choices = ['Black', 'Blue', 'Green', 'Red', 'Silver', 'White']
  const colour = await field('Colour', { kind: 'CHOICE', choices, variant: true })
  const specifications = []
  for (let number = 1; number <= 20; number++)
    specifications.push({ field: await field(`Fact ${number}`), text: `Value ${number}` })
  await sell(admin, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category,
    brand: `Acme ${own}`,
    pricePaise: 999_900,
    description: 'A phone with much to tell about it.\n\n- One\n- Two\n\n'.repeat(20),
    specifications,
    versions: choices.map((choice) => ({ options: { [colour]: choice } })),
    pictures: Array.from({ length: 12 }, (_, place) => ({ alt: `Picture ${place + 1}` })),
  })
}

for (const [page, addressOf] of [
  ['the front page', () => '/'],
  ['the page of a category', () => `/c/earbuds-${own}`],
  ['the page of a brand', () => `/brands/zorvex-${own}`],
  ['the page of a product', () => `/p/acme-${own}-pocket-${own}`],
] as const) {
  test(`${page} is fast, and ready for search engines`, async ({ baseURL }) => {
    test.setTimeout(180_000)
    const port = await freePort()
    const browser = await chromium.launch({
      args: [`--remote-debugging-port=${port}`, '--ignore-certificate-errors'],
    })
    const runs: Result[] = []
    try {
      // One run can be unlucky, so the middle one of three counts.
      for (let run = 0; run < 3; run++) {
        const answer = await lighthouse(baseURL + addressOf(), {
          port,
          logLevel: 'error',
          onlyCategories: ['performance', 'seo'],
          // Only the real shop lets search engines in. tests/addresses.test.ts looks at that.
          skipAudits: ['is-crawlable'],
        })
        // Lighthouse's Chrome is not the worker's, so what it dropped is noted here (#370).
        noteNetworkChange(droppedIn(answer!.artifacts.DevtoolsLog))
        runs.push(answer!.lhr)
      }
    } finally {
      await browser.close()
    }

    const { categories, audits } = computeMedianRun(runs)
    // The middle value of each number among the three runs counts, so that one unlucky run does not (#437).
    // Lighthouse's middle run is the middle one by its first paint and by when it answers, and its blocking time can
    // be the worst of the three: 190, 102 and 56 milliseconds on development's front page on 2026-12-30.
    const middle = (name: string) => middleOf(runs.map((run) => run.audits[name]!.numericValue!))
    // What was measured, so that every run shows how far each number is from its limit (#437): the middle values,
    // the total blocking time of each run, how many elements the page has, and the middle run's long tasks.
    const measured = Object.keys(LIMITS).map((name) => `${name} ${middle(name)}`)
    const each = runs.map((run) => run.audits['total-blocking-time']!.numericValue)
    const long = audits['long-tasks']?.details as
      { items?: { url: string; duration: number }[] } | undefined
    const tasks = (long?.items ?? []).map(
      ({ url, duration }) =>
        `${url.slice(url.lastIndexOf('/') + 1) || url} ${Math.round(duration)}`,
    )
    console.log(
      [
        `${page}: ${measured.join(', ')}`,
        `total-blocking-time of each run ${each.join(' ')}`,
        `elements ${audits['dom-size-insight']?.numericValue}`,
        `long tasks ${tasks.join(', ')}`,
      ].join('; '),
    )
    expect
      .soft(middleOf(runs.map((run) => run.categories.performance!.score!)))
      .toBeGreaterThanOrEqual(0.9)
    // Nothing here means the full 100.
    const missing = categories
      .seo!.auditRefs.map(({ id }) => audits[id]!)
      .filter(({ score }) => score !== null && score < 1)
    expect.soft(missing.map(({ title }) => title)).toEqual([])
    for (const [name, limit] of Object.entries(LIMITS)) {
      expect.soft(middle(name), name).toBeLessThanOrEqual(limit)
    }
  })
}

/** The middle one of an odd number of values. */
function middleOf(values: number[]): number {
  return values.toSorted((one, other) => one - other)[Math.floor(values.length / 2)]!
}

async function freePort(): Promise<number> {
  const probe = createServer().listen(0, '127.0.0.1')
  await once(probe, 'listening')
  const { port } = probe.address() as AddressInfo
  await new Promise((closed) => probe.close(closed))
  return port
}
