// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { readFileSync } from 'node:fs'
import { afterEach, beforeEach, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import { NewPasswordForm } from './NewPasswordForm'

const CHOOSE = '/api/v1/auth/password-reset/confirm'

beforeEach(() => {
  window.location.hash = '#secret-of-the-link'
})
afterEach(cleanup)

async function choose(password: string) {
  await userEvent.type(screen.getByLabelText('New password'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Change my password' }))
}

function shop() {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('post', CHOOSE, undefined)
  return api
}

it('changes the password with the secret of the link, and leads to sign-in', async () => {
  const api = shop()
  render(<NewPasswordForm />)

  await choose('monsoon over Pune')

  const title = await screen.findByRole('heading', { name: 'Your password is changed' })
  expect(document.activeElement).toBe(title)
  expect(screen.getByRole('link', { name: 'Sign in' }).getAttribute('href')).toBe('/login')
  expect(api.sent).toEqual([{ token: 'secret-of-the-link', password: 'monsoon over Pune' }])
})

it('says at the password that it is easy to guess', async () => {
  shop().refuses('post', CHOOSE, 'password_too_common', 400)
  render(<NewPasswordForm />)

  await choose('password123')

  expect(await screen.findByText(/easy to guess/)).toBeDefined()
  expect(document.activeElement).toBe(screen.getByLabelText('New password'))
})

it('leads on when the link no longer works', async () => {
  shop().refuses('post', CHOOSE, 'link_expired', 409)
  render(<NewPasswordForm />)

  await choose('monsoon over Pune')

  expect((await screen.findByRole('alert')).textContent).toMatch(/no longer works/)
  const another = screen.getByRole('link', { name: 'Ask for another one' })
  expect(another.getAttribute('href')).toBe('/forgot-password')
})

it('asks for a password as long as the API wants it', () => {
  const description = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: { PasswordResetNewPassword: { properties: { password: { minLength: number } } } }
    }
  }
  const { minLength } = description.components.schemas.PasswordResetNewPassword.properties.password

  render(<NewPasswordForm />)

  expect(screen.getByLabelText<HTMLInputElement>('New password').minLength).toBe(minLength)
  expect(screen.getByText(`At least ${minLength} characters.`)).toBeDefined()
})

it('asks for no password without a link', () => {
  window.location.hash = ''
  render(<NewPasswordForm />)

  expect(screen.getByRole('alert').textContent).toMatch(/open the link in our email/)
  expect(screen.queryByLabelText('New password')).toBeNull()
})
