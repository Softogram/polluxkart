import type { BrowserContext } from '@playwright/test'
import { NETWORK_CHANGED } from '../network-change'

/** What a try prints whenever its own lines run, so that the report shows a try that was refused before. */
export const RAN = 'the test itself ran'

/**
 * Says to Playwright what Chrome says when it drops a request of this context because the network of this
 * computer changed (#370). A Mac's Chrome says it only when the Mac's network changes, which would cut the
 * connections of everybody on it, so a test says it in Chrome's place.
 */
export function dropAsANetworkChangeDoes(context: BrowserContext, address: string) {
  const request = { url: () => address, failure: () => ({ errorText: NETWORK_CHANGED }) }
  ;(context as unknown as { emit(event: string, request: unknown): void }).emit(
    'requestfailed',
    request,
  )
}
