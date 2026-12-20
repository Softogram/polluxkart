import createClient from 'openapi-fetch'
import type { components, paths } from './schema'
import { sendWithin } from './send'

const send = sendWithin(20_000)

/** For client components. The browser adds the session cookie by itself. */
export const browserApi = createClient<paths>({
  // Client components are also rendered on the server, where there is no window.
  baseUrl: typeof window === 'undefined' ? '' : window.location.origin,
  fetch: sendWithToken,
})

/** Every change repeats the token of a cookie that other websites cannot read. */
async function sendWithToken(request: Request): Promise<Response> {
  if (request.method === 'GET') return send(request)

  const secondTry = request.clone()
  const response = await send(withToken(request, tokenInCookie() ?? (await newToken(request))))
  // The refusal came before anything was changed.
  return (await isTokenRefused(response))
    ? send(withToken(secondTry, await newToken(request)))
    : response
}

const tokenInCookie = () => /(?:^|; )__Host-XSRF-TOKEN=([^;]+)/.exec(document.cookie)?.[1]

/** Read from the answer, because Safari shows a script the cookie that came with it a moment too late. */
async function newToken({ url, signal }: Request): Promise<string> {
  const response = await send(new Request(new URL('/api/v1/csrf', url), { signal }))
  // Without a token, the change itself gets an answer that says what is wrong.
  if (!response.ok) return ''
  return ((await response.json()) as components['schemas']['CsrfView']).token
}

function withToken(request: Request, token: string): Request {
  request.headers.set('X-XSRF-TOKEN', token)
  return request
}

async function isTokenRefused(response: Response): Promise<boolean> {
  if (response.status !== 403) return false
  const problem: unknown = await response
    .clone()
    .json()
    .catch(() => null)
  return (problem as { code?: unknown } | null)?.code === 'csrf_invalid'
}
