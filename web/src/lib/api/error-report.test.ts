import { describe as about, expect, it } from 'vitest'
import { describe } from './error-report'
import { ApiError } from './errors'

const SHOP = 'https://shop.test'

/** A stand-in for what the browser or the server knows about its own files. */
const ours = (place: string) => place.split(SHOP)[1]

function thrown(stack: string, more: object = {}): Error {
  return Object.assign(new TypeError('no price for asha@example.com'), { stack }, more)
}

about('what is told about an error', () => {
  it.each([
    [
      'Chrome, and Node on the server',
      `TypeError: no price for asha@example.com
    at r (${SHOP}/_next/static/chunks/0-pc448.js:1:3482)
    at async Shop.sell [as onClick] (${SHOP}/_next/static/chunks/a.js:2:7)
    at new Cart (${SHOP}/_next/static/chunks/a.js:3:1)
    at ${SHOP}/_next/static/chunks/main.js:4:9
    at Array.map (<anonymous>)`,
    ],
    [
      'Safari and Firefox',
      `r@${SHOP}/_next/static/chunks/0-pc448.js:1:3482
Shop.sell@${SHOP}/_next/static/chunks/a.js:2:7
Cart@${SHOP}/_next/static/chunks/a.js:3:1
@${SHOP}/_next/static/chunks/main.js:4:9
map@[native code]`,
    ],
  ])('names each call as %s writes it', (_, stack) => {
    expect(describe(thrown(stack), ours)).toEqual({
      name: 'TypeError',
      code: null,
      frames: [
        { function: 'r', file: '/_next/static/chunks/0-pc448.js', line: 1, column: 3482 },
        { function: 'Shop.sell', file: '/_next/static/chunks/a.js', line: 2, column: 7 },
        { function: 'Cart', file: '/_next/static/chunks/a.js', line: 3, column: 1 },
        { function: '<anonymous>', file: '/_next/static/chunks/main.js', line: 4, column: 9 },
      ],
    })
  })

  it('never tells what the error says, or a name that is no name', () => {
    const found = describe(
      thrown(`Error: Asha (${SHOP}/a.js) wrote\n    at Asha Verma (${SHOP}/a.js:1:2)`, {
        name: 'asha@example.com',
        code: 'ASHA VERMA',
      }),
      ours,
    )

    expect(found).toEqual({
      name: 'Error',
      code: null,
      frames: [{ function: '<anonymous>', file: '/a.js', line: 1, column: 2 }],
    })
  })

  it('tells at most the nearest 30 calls, as many as the API takes', () => {
    const endless = Array.from({ length: 200 }, (_, i) => `    at r (${SHOP}/a.js:${i + 1}:1)`)

    const { frames } = describe(thrown(endless.join('\n')), ours)

    expect(frames).toHaveLength(30)
    expect(frames[0]!.line).toBe(1)
  })

  it('tells our own code of a failed call, and the number that React gives', () => {
    const failed = new ApiError({ code: 'unreachable', status: 0, requestId: null })
    expect(describe(failed, ours)).toMatchObject({ name: 'ApiError', code: 'unreachable' })
    const react = new Error(
      'Minified React error #418; visit https://react.dev/errors/418?args[]=Asha',
    )
    expect(describe(react, ours).code).toBe('react-418')
  })

  it('manages without a stack trace', () => {
    expect(describe(thrown('', { stack: undefined }), ours).frames).toEqual([])
  })
})
