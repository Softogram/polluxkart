import { expect, onTestFinished, vi } from 'vitest'
import type { FieldError } from '@/lib/api/errors'
import type { components, paths } from '@/lib/api/schema'

type Problem = components['schemas']['Problem']
type Method = 'get' | 'post' | 'put' | 'patch' | 'delete'

type PathWith<M extends Method> = {
  [Path in keyof paths]: paths[Path] extends Record<M, object> ? Path : never
}[keyof paths]

/** What the API's own description promises. undefined stands for an answer without content. */
type Answer<M extends Method, Path extends PathWith<M>> =
  paths[Path] extends Record<M, { responses: infer All }>
    ? BodyOf<All[Extract<keyof All, 200 | 201 | 204>]>
    : never
type BodyOf<Good> = Good extends { content: Record<string, infer Body> } ? Body : undefined

/**
 * Stands in for the API during one test. Its answers have the types of the real ones, so a test
 * cannot invent a field, or forget one. A call that the test did not expect makes it fail, except the
 * one for the token that every change needs.
 */
export function standInApi() {
  const answers: {
    method: string
    path: RegExp
    answer: (asked: URLSearchParams) => Response
  }[] = []
  const calls: string[] = []
  const sent: unknown[] = []
  const keys: (string | null)[] = []
  const surprises: string[] = []

  vi.stubGlobal('fetch', async (request: Request) => {
    const { pathname, search, searchParams } = new URL(request.url)
    const call = `${request.method} ${pathname}${search}`
    calls.push(call)
    // The newest first, so that a test can change its mind.
    const found = answers.findLast(
      ({ method, path }) => method === request.method && path.test(pathname),
    )
    if (!found) {
      surprises.push(call)
      throw new TypeError(`the test has no answer for ${call}`)
    }
    const body = await request.text()
    const isJson = request.headers.get('Content-Type')?.startsWith('application/json')
    if (body) sent.push(isJson ? JSON.parse(body) : body)
    if (request.method !== 'GET') keys.push(request.headers.get('Idempotency-Key'))
    return found.answer(searchParams)
  })
  onTestFinished(() => {
    vi.unstubAllGlobals()
    expect(surprises, 'calls that the test did not expect').toEqual([])
  })

  const add = (method: Method, path: string, answer: (asked: URLSearchParams) => Response) =>
    answers.push({
      method: method.toUpperCase(),
      path: new RegExp(`^${path.replace(/\{\w+\}/g, '[^/]+')}$`),
      answer,
    })

  add('get', '/api/v1/csrf', () => Response.json({ token: 'token-1' }))

  return {
    /** Every call so far, such as "GET /api/v1/health". */
    calls: calls as readonly string[],
    /** The bodies of those that had one, and a text for what is no JSON. */
    sent: sent as readonly unknown[],
    /** The Idempotency-Key of each call that changes something, or null. */
    keys: keys as readonly (string | null)[],

    answers<M extends Method, Path extends PathWith<M>>(
      method: M,
      path: Path,
      /** Or what makes it from the part of the address behind the question mark. */
      body: Answer<M, Path> | ((asked: URLSearchParams) => Answer<M, Path>),
    ) {
      add(method, path, (asked) => {
        const answer: unknown = typeof body === 'function' ? body(asked) : body
        return answer === undefined ? new Response(null, { status: 204 }) : Response.json(answer)
      })
    },

    /** Hands out a file of this type, such as application/pdf, that holds this text. */
    handsOut<M extends 'get' | 'post'>(method: M, path: PathWith<M>, type: string, text: string) {
      add(method, path, () => new Response(text, { headers: { 'Content-Type': type } }))
    },

    refuses<M extends Method>(
      method: M,
      path: PathWith<M>,
      code: Problem['code'],
      status: number,
      errors: FieldError[] = [],
    ) {
      const problem: Problem = {
        type: 'about:blank',
        title: '',
        requestId: 'request-1',
        code,
        status,
        errors,
      }
      add(method, path, () =>
        Response.json(problem, {
          status,
          headers: { 'Content-Type': 'application/problem+json' },
        }),
      )
    },
  }
}
