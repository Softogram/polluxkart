// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import { ForgotForm } from './ForgotForm'

const ASK = '/api/v1/auth/password-reset/request'

afterEach(cleanup)

async function askFor(email: string) {
  await userEvent.type(screen.getByLabelText('Email address'), email)
  await userEvent.click(screen.getByRole('button', { name: 'Send me a link' }))
}

function shop() {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('post', ASK, undefined)
  return api
}

it('asks for a link, and does not claim that there is an account', async () => {
  const api = shop()
  render(<ForgotForm />)

  await askFor('priya@example.com')

  const title = await screen.findByRole('heading', { name: 'Look into your inbox' })
  expect(document.activeElement).toBe(title)
  expect(screen.getByText(/has an account/).textContent).toMatch(/^If priya@example.com has/)
  expect(api.sent).toEqual([{ email: 'priya@example.com' }])

  await userEvent.click(screen.getByRole('button', { name: 'Send it again' }))
  expect(await screen.findByText('We sent it again.')).toBeDefined()
  expect(api.sent).toHaveLength(2)
})

it('goes back for another address', async () => {
  shop()
  render(<ForgotForm />)
  await askFor('priya@example.com')

  await userEvent.click(await screen.findByRole('button', { name: 'Use another address' }))

  expect(screen.getByRole('button', { name: 'Send me a link' })).toBeDefined()
})

it('says how long to wait after too many', async () => {
  shop().refuses('post', ASK, 'rate_limited', 429)
  render(<ForgotForm />)

  await askFor('priya@example.com')

  expect((await screen.findByRole('alert')).textContent).toMatch(/That was a lot/)
})
