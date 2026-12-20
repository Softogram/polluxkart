import { ESLint } from 'eslint'
import { describe, expect, it } from 'vitest'

const eslint = new ESLint()

async function problemsIn(code: string, filePath = 'src/app/(store)/page.tsx') {
  const [result] = await eslint.lintText(code, { filePath })
  return result!.messages.map((problem) => problem.message)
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

  it.each(["import { standInApi } from '@/test/api'", "import { standInApi } from '../../test/api'"])(
    'is refused when it uses the made-up data of tests: %s',
    async (code) => {
      expect(await problemsIn(code)).toEqual([expect.stringContaining('never reaches a shopper')])
    },
  )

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
    expect(await problemsIn(code, 'src/lib/a.test.ts')).toEqual([
      expect.stringContaining('looks like one that passed'),
    ])
  })

  it('may stand in for the API, and run for several values', async () => {
    const code = "import { standInApi } from '@/test/api'\nit.each([1])('a', () => standInApi())"

    expect(await problemsIn(code, 'src/lib/a.test.ts')).toEqual([])
  })
})
