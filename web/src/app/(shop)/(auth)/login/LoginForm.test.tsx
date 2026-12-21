// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { Route } from 'next'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import { standInApi } from '@/test/api'
import { LoginForm } from './LoginForm'

vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn() }))

const LOGIN = '/api/v1/auth/login'
const ACCOUNT = '/account' as Route
const PRIYA = { email: 'priya@example.com', password: 'monsoon over Pune' }

beforeEach(() => void vi.mocked(openAnew).mockClear())
afterEach(cleanup)

async function signIn({ email, password } = PRIYA) {
  await userEvent.type(screen.getByRole('textbox', { name: 'Email address' }), email)
  if (password) await userEvent.type(screen.getByLabelText('Password'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

function shop() {
  const api = standInApi()
  api.answers('post', LOGIN, undefined)
  return api
}

it('signs in and goes on to where the shopper wanted to go', async () => {
  const api = shop()
  render(<LoginForm next={ACCOUNT} />)

  await signIn()

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith(ACCOUNT))
  expect(api.sent).toEqual([PRIYA])
})

it('does not say which of the two is wrong', async () => {
  shop().refuses('post', LOGIN, 'invalid_credentials', 401)
  render(<LoginForm next={ACCOUNT} />)

  await signIn()

  expect((await screen.findByRole('alert')).textContent).toMatch(/do not belong together/)
  expect(screen.getByLabelText('Password').getAttribute('aria-invalid')).toBeNull()
  expect(openAnew).not.toHaveBeenCalled()
})

it('asks for a password before it sends anything', async () => {
  const api = standInApi()
  render(<LoginForm next={ACCOUNT} />)

  await signIn({ ...PRIYA, password: '' })

  expect(document.activeElement).toBe(screen.getByLabelText('Password'))
  expect(api.calls).toEqual([])
})

/** The first sign-in with Google makes an account, also from this page. */
it('says what continuing with Google means, right under its button', () => {
  render(<LoginForm next={ACCOUNT} />)

  const google = screen.getByRole('link', { name: 'Continue with Google' })
  expect(google.nextElementSibling?.textContent).toBe(
    'By continuing with Google, you agree to our Terms and conditions and our Privacy policy.',
  )
  expect(screen.queryAllByRole('checkbox')).toEqual([])
})
