// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { readFileSync } from 'node:fs'
import { afterEach, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import { RegisterForm } from './RegisterForm'

afterEach(cleanup)

const REGISTER = '/api/v1/auth/register'
const PRIYA = { email: 'priya@example.com', password: 'monsoon over Pune' }
/** What the form sends for Priya, who did not touch the box. */
const SENT = { ...PRIYA, marketingEmails: false, acceptsTerms: true }

const password = () => screen.getByLabelText<HTMLInputElement>('Password')

async function fillIn({ email, password: text }: typeof PRIYA) {
  await userEvent.type(screen.getByRole('textbox', { name: 'Email address' }), email)
  await userEvent.type(password(), text)
  await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
}

function shop() {
  const api = standInApi()
  api.answers('post', REGISTER, undefined)
  return api
}

it('asks for an account and says where to go on', async () => {
  const api = shop()
  render(<RegisterForm />)

  await fillIn(PRIYA)

  const title = await screen.findByRole('heading', { name: 'Look into your inbox' })
  expect(document.activeElement).toBe(title)
  expect(screen.getByText(PRIYA.email)).toBeDefined()
  expect(api.sent).toEqual([SENT])
})

it('sends the email again, and says when that was too often', async () => {
  const api = shop()
  render(<RegisterForm />)
  await fillIn(PRIYA)

  await userEvent.click(await screen.findByRole('button', { name: 'Send it again' }))
  expect(await screen.findByText('We sent it again.')).toBeDefined()
  expect(api.sent).toEqual([SENT, SENT])

  api.refuses('post', REGISTER, 'rate_limited', 429)
  await userEvent.click(screen.getByRole('button', { name: 'Send it again' }))
  expect((await screen.findByText(/That was a lot/)).getAttribute('role')).toBe('status')
})

it('goes back for another address', async () => {
  shop()
  render(<RegisterForm />)
  await fillIn(PRIYA)

  await userEvent.click(await screen.findByRole('button', { name: 'Use another address' }))

  expect(screen.getByRole('button', { name: 'Create account' })).toBeDefined()
})

it('says at the password that it is easy to guess', async () => {
  const api = shop()
  api.refuses('post', REGISTER, 'password_too_common', 400)
  render(<RegisterForm />)

  await fillIn({ ...PRIYA, password: 'password123' })

  expect(await screen.findByText(/easy to guess/)).toBeDefined()
  expect(password().getAttribute('aria-invalid')).toBe('true')
})

it('shows the password to its owner when asked', async () => {
  render(<RegisterForm />)
  expect(password().type).toBe('password')

  const button = screen.getByRole('button', { name: 'Show password' })
  await userEvent.click(button)

  expect(password().type).toBe('text')
  expect(button.getAttribute('aria-pressed')).toBe('true')
})

it('asks for a password as long as the API wants it', () => {
  const description = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: { RegistrationNewAccount: { properties: { password: { minLength: number } } } }
    }
  }
  const { minLength } = description.components.schemas.RegistrationNewAccount.properties.password

  render(<RegisterForm />)

  expect(password().minLength).toBe(minLength)
  expect(screen.getByText(`At least ${minLength} characters.`)).toBeDefined()
})

const offers = () =>
  screen.getByRole<HTMLInputElement>('checkbox', { name: 'Send me offers and news by email' })

it('opens with every box empty', () => {
  render(<RegisterForm />)

  expect(offers().checked).toBe(false)
  expect(screen.getAllByRole<HTMLInputElement>('checkbox').filter((box) => box.checked)).toEqual([])
  expect(offers().getAttribute('aria-describedby')).toBe('offers-hint')
  expect(document.getElementById('offers-hint')?.textContent).toBe(
    'You can stop them at any time on your account page.',
  )
})

it('asks for offers only when the box was ticked, and again with the same choice', async () => {
  const api = shop()
  render(<RegisterForm />)

  await userEvent.click(offers())
  await fillIn(PRIYA)
  await userEvent.click(await screen.findByRole('button', { name: 'Send it again' }))
  await screen.findByText('We sent it again.')

  const ticked = { ...SENT, marketingEmails: true }
  expect(api.sent).toEqual([ticked, ticked])
})

it('says above the button what creating an account means, with both texts', () => {
  render(<RegisterForm />)

  const sentence = screen.getByText(/By creating an account/)
  expect(sentence.textContent).toBe(
    'By creating an account, you agree to our Terms and conditions and our Privacy policy.',
  )
  expect(
    within(sentence)
      .getAllByRole('link')
      .map((link) => link.getAttribute('href')),
  ).toEqual(['/terms', '/privacy'])
  // Nothing stands between the sentence and the button that it is about.
  expect(sentence.nextElementSibling).toBe(screen.getByRole('button', { name: 'Create account' }))
})

it('says what continuing with Google means, right under its button', () => {
  render(<RegisterForm />)

  const google = screen.getByRole('link', { name: 'Continue with Google' })
  const sentence = google.nextElementSibling as HTMLElement
  expect(sentence.textContent).toBe(
    'By continuing with Google, you agree to our Terms and conditions and our Privacy policy.',
  )
  expect(
    within(sentence)
      .getAllByRole('link')
      .map((link) => link.getAttribute('href')),
  ).toEqual(['/terms', '/privacy'])
})
