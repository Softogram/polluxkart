// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import { standInApi } from '@/test/api'
import { SignOutButton } from './SignOutButton'

vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn() }))

const LOGOUT = '/api/v1/auth/logout'

beforeEach(() => void vi.mocked(openAnew).mockClear())
afterEach(cleanup)

it('signs out and goes back to the shop', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('post', LOGOUT, undefined)
  render(<SignOutButton />)

  await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith('/'))
  expect(api.calls).toContain(`POST ${LOGOUT}`)
})

it('says so when somebody is still signed in', async () => {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.refuses('post', LOGOUT, 'service_unavailable', 503)
  render(<SignOutButton />)

  await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))

  expect((await screen.findByRole('alert')).textContent).toMatch(/^You are still signed in\./)
  expect(openAnew).not.toHaveBeenCalled()
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Sign out' }).disabled).toBe(false)
})
