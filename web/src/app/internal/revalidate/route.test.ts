import { beforeEach, expect, it, vi } from 'vitest'
import { POST } from './route'

const { revalidateTag } = vi.hoisted(() => ({ revalidateTag: vi.fn() }))
vi.mock('next/cache', () => ({ revalidateTag }))

const SECRET = 'a-secret-that-only-this-test-knows'

beforeEach(() => {
  revalidateTag.mockClear()
  vi.stubEnv('REVALIDATE_SECRET', SECRET)
})

const report = (body: string, authorization?: string) =>
  POST(
    new Request('http://web:3000/internal/revalidate', {
      method: 'POST',
      body,
      headers: authorization === undefined ? {} : { Authorization: authorization },
    }),
  )

it('forgets what changed, at once', async () => {
  const answer = await report('{"tags":["product:galaxy-a56","home"]}', `Bearer ${SECRET}`)

  expect(answer.status).toBe(204)
  expect(revalidateTag.mock.calls).toEqual([
    ['product:galaxy-a56', { expire: 0 }],
    ['home', { expire: 0 }],
  ])
})

it.each([undefined, '', 'Bearer ', 'Bearer wrong', SECRET, `Bearer ${SECRET}x`, `Basic ${SECRET}`])(
  'refuses a caller who says %j',
  async (authorization) => {
    const answer = await report('{"tags":["home"]}', authorization)

    expect(answer.status).toBe(401)
    expect(revalidateTag).not.toHaveBeenCalled()
  },
)

it.each([
  '',
  'not json',
  'null',
  '[]',
  '{}',
  '{"tags":"home"}',
  '{"tags":[]}',
  '{"tags":["home","everything"]}',
  JSON.stringify({ tags: Array(101).fill('home') }),
])('changes nothing when it does not understand all of it: %s', async (body) => {
  const answer = await report(body, `Bearer ${SECRET}`)

  expect(answer.status).toBe(400)
  expect(revalidateTag).not.toHaveBeenCalled()
})
