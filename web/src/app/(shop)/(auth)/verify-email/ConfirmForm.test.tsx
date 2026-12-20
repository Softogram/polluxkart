// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { ConfirmForm } from './ConfirmForm'

const CONFIRM = '/api/v1/auth/verify-email'

beforeEach(() => {
  window.location.hash = '#secret-of-the-link'
})
afterEach(cleanup)

async function confirmWith(password: string) {
  await userEvent.type(screen.getByLabelText('Password'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Confirm my address' }))
}

function shop() {
  const api = standInApi()
  api.answers('post', CONFIRM, undefined)
  api.answers('get', '/api/v1/auth/session', { signedIn: true, name: null })
  return api
}

it('finishes the account with the link and the password', async () => {
  const api = shop()
  render(<ConfirmForm />)

  await confirmWith('monsoon over Pune')

  const title = await screen.findByRole('heading', { name: 'Your account is ready' })
  expect(document.activeElement).toBe(title)
  expect(screen.getByText(/You are signed in/)).toBeDefined()
  expect(screen.getByRole('link', { name: 'Go to the shop' }).getAttribute('href')).toBe('/')
  expect(api.sent).toEqual([{ token: 'secret-of-the-link', password: 'monsoon over Pune' }])
  // For the header, which stays and still says "Sign in".
  await vi.waitFor(() => expect(api.calls.at(-1)).toBe('GET /api/v1/auth/session'))
})

it('says at the password that it is the wrong one', async () => {
  const api = shop()
  api.refuses('post', CONFIRM, 'wrong_password', 400)
  render(<ConfirmForm />)

  await confirmWith('monsoon over Mumbai')

  expect(await screen.findByText(/not the password that you chose/)).toBeDefined()
  expect(document.activeElement).toBe(screen.getByLabelText('Password'))
})

it('leads on when the link no longer works', async () => {
  const api = shop()
  api.refuses('post', CONFIRM, 'link_expired', 409)
  render(<ConfirmForm />)

  await confirmWith('monsoon over Pune')

  expect((await screen.findByRole('alert')).textContent).toMatch(/no longer works/)
  const links = screen.getAllByRole('link').map((link) => link.getAttribute('href'))
  expect(links).toEqual(['/login', '/register'])
})

it('asks for no password without a link, and takes one that comes later', () => {
  window.location.hash = ''
  render(<ConfirmForm />)
  expect(screen.getByRole('alert').textContent).toMatch(/open the link in our email/)
  expect(screen.queryByLabelText('Password')).toBeNull()

  act(() => {
    window.location.hash = '#another'
    window.dispatchEvent(new HashChangeEvent('hashchange'))
  })

  expect(screen.getByLabelText('Password')).toBeDefined()
})
