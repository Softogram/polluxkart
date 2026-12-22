import { ESLint } from 'eslint'
import { beforeAll, describe, expect, it } from 'vitest'

const eslint = new ESLint()

// The first lint loads the whole setup: 2 seconds on a quiet laptop, and 17 during a full check, when it
// counted against the 5 seconds of whichever test came first and failed it (2026-12-21). It happens here,
// with time of its own, so that every test measures only its own lint.
beforeAll(async () => {
  await eslint.lintText('export {}', { filePath: 'src/app/(shop)/(store)/page.tsx' })
}, 120_000)

/** What our own rules say, and not those that come with ESLint's plugins. */
async function problemsIn(code: string, filePath = 'src/app/(shop)/(store)/page.tsx') {
  const [result] = await eslint.lintText(code, { filePath })
  return result!.messages
    .filter(({ ruleId }) => ruleId?.startsWith('no-restricted-') ?? true)
    .map((problem) => problem.message)
}

describe('a page', () => {
  it.each([
    "fetch('/somewhere')",
    "window.fetch('/somewhere')",
    "globalThis.fetch('/somewhere')",
    "import createClient from 'openapi-fetch'",
    "export const address = '/api/v1/health'",
    'export const address = (id: string) => `/api/v1/orders/${id}`',
  ])('is refused when it goes around the API clients: %s', async (code) => {
    expect(await problemsIn(code)).toEqual([expect.stringContaining('src/lib/api')])
  })

  it.each([
    'bg-white',
    'p-4 text-gray-500',
    'hover:bg-teal-500',
    'bg-black/80',
    'text-[13px]',
    'bg-[#fff]',
    'dark:bg-background',
  ])('is refused when it leaves the theme: %s', async (classes) => {
    const refused = [expect.stringContaining('src/styles/globals.css')]

    expect((await problemsIn(`<p className="${classes}" />`)).slice(0, 1)).toEqual(refused)
    expect((await problemsIn(`<p className={\`${classes}\`} />`)).slice(0, 1)).toEqual(refused)
  })

  it.each([
    'bg-primary text-primary-foreground hover:bg-primary/90',
    'data-[state=open]:animate-fade-in',
    'text-sm border-2 text-chart-1',
  ])('may use the theme: %s', async (classes) => {
    expect(await problemsIn(`<p className="${classes}" />`)).toEqual([])
  })

  it.each([
    "import { standInApi } from '@/test/api'",
    "import { standInApi } from '../../test/api'",
  ])('is refused when it uses the made-up data of tests: %s', async (code) => {
    expect(await problemsIn(code)).toEqual([expect.stringContaining('never reaches a shopper')])
  })

  it.each([
    'export const total = (a: { amountPaise: number }, feePaise: number) => a.amountPaise + feePaise',
    'export const twice = (pricePaise: number) => pricePaise * 2',
    'export const rupees = (line: { pricePaise: number }) => line.pricePaise / 100',
    'export const left = (paise: number) => 100 - paise',
    'export function sum(totalPaise: number) { totalPaise += 1; return totalPaise }',
    'export function next(line: { amountPaise: number }) { line.amountPaise++ }',
  ])('is refused when it works out an amount: %s', async (code) => {
    expect(await problemsIn(code)).toEqual([expect.stringContaining('never works out an amount')])
  })

  it.each([
    'export const isFree = (feePaise: number) => feePaise === 0',
    'export const shown = (line: { discountPaise: number }) => line.discountPaise > 0',
    'export const more = (quantity: number) => quantity + 1',
  ])('may compare amounts and count things: %s', async (code) => {
    expect(await problemsIn(code)).toEqual([])
  })

  it('may turn paise into text in the one file for it', async () => {
    expect(
      await problemsIn('export const rupees = (paise: number) => paise / 100', 'src/lib/format.ts'),
    ).toEqual([])
  })

  it('may use a client', async () => {
    expect(await problemsIn("serverApi.GET('/api/v1/health')")).toEqual([])
  })

  it('may be a client itself', async () => {
    expect(await problemsIn("fetch('/api/v1/health')", 'src/lib/api/send.ts')).toEqual([])
  })
})

describe('a test', () => {
  it.each([
    "it.only('a', () => {})",
    "it.skip('a', () => {})",
    "describe.skip('a', () => {})",
    "test.todo('a')",
    "it.skipIf(true)('a', () => {})",
    "it.runIf(false)('a', () => {})",
    "it.skip.each([1])('a', () => {})",
  ])('is refused when it does not run: %s', async (code) => {
    expect(await problemsIn(code, 'src/lib/sign-in.test.ts')).toEqual([
      expect.stringContaining('looks like one that passed'),
    ])
  })

  it('may stand in for the API, and run for several values', async () => {
    const code = "import { standInApi } from '@/test/api'\nit.each([1])('a', () => standInApi())"

    expect(await problemsIn(code, 'src/lib/sign-in.test.ts')).toEqual([])
  })
})

describe('a test in a browser', () => {
  it.each([
    ["test.skip('a', () => {})", 'looks like one that passed'],
    ["test.fixme('a', () => {})", 'looks like one that passed'],
    ["test.describe.only('a', () => {})", 'looks like one that passed'],
    ['await page.waitForTimeout(500)', 'Wait for what you need'],
  ])('is refused: %s', async (code, why) => {
    expect(await problemsIn(code, 'e2e/pages.spec.ts')).toEqual([expect.stringContaining(why)])
  })
})

describe('code that goes wrong without anybody noticing', () => {
  it.each([
    ['no-explicit-any', 'export const a = (b: any) => String(b)'],
    ['ban-ts-comment', '// @ts-ignore\nexport const a: string = 1'],
    ['no-floating-promises', 'export function a() {\n  Promise.resolve()\n}'],
    ['no-unused-vars', 'const a = 1\nexport {}'],
    [
      'rules-of-hooks',
      "import { useState } from 'react'\nexport function A({ b }: { b: boolean }) {\n  if (b) useState(1)\n  return null\n}",
    ],
    [
      'exhaustive-deps',
      "import { useEffect } from 'react'\nexport function A({ b }: { b: string }) {\n  useEffect(() => console.info(b), [])\n  return null\n}",
    ],
    ['click-events-have-key-events', 'export const A = () => <div onClick={() => {}}>Buy</div>'],
    ['alt-text', 'export const A = () => <img src="/a.png" />'],
    ['label-has-associated-control', 'export const A = () => <label>Pincode</label>'],
    ['no-img-element', 'export const A = () => <img src="/a.png" alt="A phone" />'],
  ])('is refused: %s', async (rule, code) => {
    const [result] = await eslint.lintText(code, { filePath: 'src/app/(shop)/(store)/page.tsx' })

    expect(result!.messages.map(({ ruleId }) => ruleId)).toContainEqual(
      expect.stringContaining(rule),
    )
  })
})
