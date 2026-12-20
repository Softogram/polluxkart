// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import SecurityPage from './page'

vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh: vi.fn() }) }))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))

afterEach(cleanup)

it.each([
  [true, 'Change your password'],
  [false, 'You sign in with Google'],
])('with a password (%s), it says "%s"', async (hasPassword, title) => {
  const api = standInApi()
  api.answers('get', '/api/v1/me', { email: 'priya@example.com', role: 'CUSTOMER', hasPassword })
  api.answers('get', '/api/v1/me/sessions', { items: [] })

  render(await SecurityPage())

  const titles = screen.getAllByRole('heading', { level: 2 }).map(({ textContent }) => textContent)
  expect(titles).toEqual(['Where you are signed in', title])
})
