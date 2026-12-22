import { vi } from 'vitest'

/**
 * Holds the request of this method and address back, the first time or every time, until the test lets it go, so
 * that its answer comes after the answers of later requests. Call it after standInApi(), which it passes on to.
 */
export function holdBack(method: string, pathname: string, { onlyTheFirst = true } = {}) {
  let letGo!: () => void
  const free = new Promise<void>((resolve) => (letGo = resolve))
  let held = 0
  const real = globalThis.fetch
  vi.stubGlobal('fetch', async (request: Request) => {
    const isIt = request.method === method && new URL(request.url).pathname === pathname
    if (isIt && (!onlyTheFirst || held === 0)) {
      held++
      await free
    }
    return real(request)
  })
  return {
    letGo,
    /** How many it holds, or held, so far. */
    held: () => held,
  }
}
