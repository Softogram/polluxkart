import { readFile } from 'node:fs/promises'
import openapiTS, { astToString, COMMENT_HEADER } from 'openapi-typescript'
import { expect, it } from 'vitest'

it('has the types that belong to the current API', async () => {
  const description = new URL('../../../../api/openapi/openapi.json', import.meta.url)
  const committed = await readFile(new URL('./schema.d.ts', import.meta.url), 'utf8')

  const current = COMMENT_HEADER + astToString(await openapiTS(description))

  expect(committed, 'run pnpm gen-api and commit the file').toBe(current)
})
