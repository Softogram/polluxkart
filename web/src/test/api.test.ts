import { describe, expect, it } from 'vitest'
import { catalogApi } from '@/lib/api/catalog'
import { ApiError, unwrap } from '@/lib/api/errors'
import { standInApi } from './api'

const health = () => unwrap(catalogApi('home').GET('/api/v1/health'))

describe('the stand-in for the API', () => {
  it('gives the answer that the test wrote, and remembers the call', async () => {
    const api = standInApi()
    api.answers('get', '/api/v1/health', { status: 'UP' })

    expect(await health()).toEqual({ status: 'UP' })
    expect(api.calls).toEqual(['GET /api/v1/health'])
  })

  // "pnpm typecheck" fails when one of these lines is no longer wrong.
  it('cannot give an answer that the API never gives', () => {
    const api = standInApi()
    api.answers('post', '/api/v1/auth/logout', undefined)
    // @ts-expect-error A field is missing.
    api.answers('get', '/api/v1/health', {})
    // @ts-expect-error A field is invented.
    api.answers('get', '/api/v1/health', { status: 'UP', since: 'today' })
    // @ts-expect-error The address does not exist.
    api.answers('get', '/api/v1/nothing', undefined)
    // @ts-expect-error The code does not exist.
    api.refuses('get', '/api/v1/health', 'too_tired', 503)

    expect(api.calls).toEqual([])
  })

  it('refuses the way the API does', async () => {
    const api = standInApi()
    api.refuses('get', '/api/v1/health', 'service_unavailable', 503)

    const error = await health().catch((thrown: unknown) => thrown)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: 'service_unavailable', status: 503 })
  })

  it('refuses a form with the mistakes in it', async () => {
    const api = standInApi()
    const mistakes = [{ field: 'name', code: 'required' }] as const
    api.refuses('get', '/api/v1/health', 'validation_failed', 400, [...mistakes])

    await expect(health()).rejects.toMatchObject({ fieldErrors: mistakes })
  })

  // Otherwise a page would show its error state, and a careless test would be content with that.
  it.fails('makes a test fail that calls something it has no answer for', async () => {
    standInApi()

    await health().catch(() => 'the page goes on')
  })

  // A page must not ask more often when the shop grows.
  it('shows when a page asks once for each thing in a list', async () => {
    const callsWith = async (load: (count: number) => Promise<unknown>, count: number) => {
      const api = standInApi()
      api.answers('get', '/api/v1/health', { status: 'UP' })
      await load(count)
      return api.calls.length
    }
    const careless = (count: number) => Promise.all(Array.from({ length: count }, health))
    const careful = () => health()

    expect(await callsWith(careless, 20)).not.toBe(await callsWith(careless, 2))
    expect(await callsWith(careful, 20)).toBe(await callsWith(careful, 2))
  })
})
