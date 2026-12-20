// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import LoginPage from './page'

afterEach(cleanup)

const GOOGLE = '/api/v1/auth/google/start?next='

const open = async (address: Record<string, string | string[]>) =>
  render(
    await LoginPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(address),
    }),
  )

const google = () => screen.getByRole('link', { name: 'Continue with Google' })

it.each([
  ['nothing', {}, '%2F'],
  ['a page of ours', { next: '/search?q=a&brand=b' }, '%2Fsearch%3Fq%3Da%26brand%3Db'],
  ['another website', { next: 'https://evil.test' }, '%2F'],
  ['two pages', { next: ['/account', '/'] }, '%2Faccount'],
])('takes %s in its address along to Google', async (_, address, next) => {
  await open(address)

  expect(google().getAttribute('href')).toBe(GOOGLE + next)
  expect(screen.queryByRole('alert')).toBeNull()
})

it('says why signing in with Google did not work, and lets them try again', async () => {
  await open({ next: '/account', problem: 'google_not_linked' })

  expect(screen.getByRole('alert').textContent).toMatch(/has an account here already/)
  expect(google().getAttribute('href')).toBe(`${GOOGLE}%2Faccount`)
})

it('never shows words that somebody wrote into a link', async () => {
  await open({ problem: 'Call this number to unlock your account' })

  expect(screen.getByRole('alert').textContent).toMatch(/^Something went wrong on our side/)
})
