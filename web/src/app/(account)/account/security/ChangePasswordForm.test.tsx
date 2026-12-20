// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { readFileSync } from 'node:fs'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { ChangePasswordForm } from './ChangePasswordForm'

const CHANGE = '/api/v1/me/password'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const current = () => screen.getByLabelText<HTMLInputElement>('Current password')
const next = () => screen.getByLabelText<HTMLInputElement>('New password')

async function change(from: string, to: string) {
  await userEvent.type(current(), from)
  await userEvent.type(next(), to)
  await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
}

function shop() {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('post', CHANGE, undefined)
  return api
}

it('changes the password, says so, and leaves neither of them on the screen', async () => {
  const api = shop()
  render(<ChangePasswordForm />)

  await change('monsoon over Pune', 'monsoon over Mumbai')

  expect((await screen.findByText(/Your password is changed/)).getAttribute('role')).toBe('status')
  expect(api.sent).toEqual([
    { currentPassword: 'monsoon over Pune', password: 'monsoon over Mumbai' },
  ])
  expect(current().value).toBe('')
  expect(next().value).toBe('')
  expect(refresh).toHaveBeenCalledOnce()

  await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['wrong_current_password', /not your current password/, 'Current password'],
  ['password_too_common', /easy to guess/, 'New password'],
] as const)('says %s at the right field', async (code, sentence, label) => {
  shop().refuses('post', CHANGE, code, 400)
  render(<ChangePasswordForm />)

  await change('monsoon over Pune', 'password123')

  expect(await screen.findByText(sentence)).toBeDefined()
  expect(document.activeElement).toBe(screen.getByLabelText(label))
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('asks for a password as long as the API wants it', () => {
  const description = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: { PasswordChange: { properties: { password: { minLength: number } } } }
    }
  }

  render(<ChangePasswordForm />)

  const { password } = description.components.schemas.PasswordChange.properties
  expect(next().minLength).toBe(password.minLength)
})
