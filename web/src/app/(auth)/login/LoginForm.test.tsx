// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import { standInApi } from '@/test/api'
import { LoginForm } from './LoginForm'

vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn() }))

const LOGIN = '/api/v1/auth/login'
const PRIYA = { email: 'priya@example.com', password: 'monsoon over Pune' }

beforeEach(() => void vi.mocked(openAnew).mockClear())
afterEach(() => {
  cleanup()
  window.history.replaceState(null, '', '/')
})

async function signIn({ email, password } = PRIYA) {
  await userEvent.type(screen.getByRole('textbox', { name: 'Email address' }), email)
  if (password) await userEvent.type(screen.getByLabelText('Password'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

function shop() {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('post', LOGIN, undefined)
  return api
}

it.each([
  ['/login', '/'],
  ['/login?next=%2Faccount', '/account'],
  ['/login?next=https%3A%2F%2Fevil.test', '/'],
])('signs in at %s and goes on to %s', async (address, page) => {
  window.history.replaceState(null, '', address)
  const api = shop()
  render(<LoginForm />)

  await signIn()

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith(page))
  expect(api.sent).toEqual([PRIYA])
})

it('does not say which of the two is wrong', async () => {
  shop().refuses('post', LOGIN, 'invalid_credentials', 401)
  render(<LoginForm />)

  await signIn()

  expect((await screen.findByRole('alert')).textContent).toMatch(/do not belong together/)
  expect(screen.getByLabelText('Password').getAttribute('aria-invalid')).toBeNull()
  expect(openAnew).not.toHaveBeenCalled()
})

it('asks for a password before it sends anything', async () => {
  const api = standInApi()
  render(<LoginForm />)

  await signIn({ ...PRIYA, password: '' })

  expect(document.activeElement).toBe(screen.getByLabelText('Password'))
  expect(api.calls).toEqual([])
})
