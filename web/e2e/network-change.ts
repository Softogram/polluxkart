import path from 'node:path'

/**
 * Chrome watches this computer's network. When the computer's addresses change, for example when the Wi-Fi joins
 * again after a sleep, Chrome closes every connection it holds, also those to `localhost`, and each request on its
 * way fails with this error (#370). Only that watch makes it: no answer of a server can.
 */
export const NETWORK_CHANGED = 'net::ERR_NETWORK_CHANGED'

/** Whether Chrome gave up a request because the network of this computer changed, from Playwright's `failure()`. */
export const isANetworkChange = (errorText: string | undefined) => errorText === NETWORK_CHANGED

/** One line of what Chrome told Lighthouse, as its `DevtoolsLog` holds it. */
export interface DevtoolsEvent {
  method: string
  params?: unknown
}

/** The addresses of the requests that Chrome gave up in a Lighthouse run because this computer's network changed. */
export function droppedIn(log: readonly DevtoolsEvent[]): string[] {
  const addresses = new Map<string, string>()
  const dropped: string[] = []
  for (const { method, params } of log) {
    if (method === 'Network.requestWillBeSent' && isSent(params))
      addresses.set(params.requestId, params.request.url)
    if (
      method === 'Network.loadingFailed' &&
      isFailed(params) &&
      isANetworkChange(params.errorText)
    )
      dropped.push(addresses.get(params.requestId) ?? `the request ${params.requestId}`)
  }
  return dropped
}

const isSent = (params: unknown): params is { requestId: string; request: { url: string } } =>
  typeof params === 'object' &&
  params !== null &&
  'requestId' in params &&
  'request' in params &&
  typeof params.request === 'object' &&
  params.request !== null &&
  'url' in params.request

const isFailed = (params: unknown): params is { requestId: string; errorText: string } =>
  typeof params === 'object' && params !== null && 'requestId' in params && 'errorText' in params

/**
 * The two notes of one try of a test: what Chrome dropped during it, and how it ended. They are files, because the
 * second try runs in a new worker process. Playwright empties the folder of the project when a run begins.
 */
export function notesOf(outputDir: string, testId: string, retry: number) {
  const folder = path.join(outputDir, 'network-changes')
  return {
    dropped: path.join(folder, `${testId}-${retry}.dropped`),
    ended: path.join(folder, `${testId}-${retry}.ended`),
  }
}
