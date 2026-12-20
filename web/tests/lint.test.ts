import { ESLint } from 'eslint'
import { describe, expect, it } from 'vitest'

const eslint = new ESLint()

async function problemsIn(code: string, filePath = 'src/app/(store)/page.tsx') {
  const [result] = await eslint.lintText(code, { filePath })
  return result!.messages.map((problem) => problem.message)
}

describe('a page that goes around the API clients', () => {
  it.each([
    "fetch('/somewhere')",
    "window.fetch('/somewhere')",
    "globalThis.fetch('/somewhere')",
    "import createClient from 'openapi-fetch'",
    "export const address = '/api/v1/health'",
    'export const address = (id: string) => `/api/v1/orders/${id}`',
  ])('is refused: %s', async (code) => {
    expect(await problemsIn(code)).toEqual([expect.stringContaining('src/lib/api')])
  })

  it('may use a client', async () => {
    expect(await problemsIn("serverApi.GET('/api/v1/health')")).toEqual([])
  })

  it('may be a client itself', async () => {
    expect(await problemsIn("fetch('/api/v1/health')", 'src/lib/api/send.ts')).toEqual([])
  })
})
