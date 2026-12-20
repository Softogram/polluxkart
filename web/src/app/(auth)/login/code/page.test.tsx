// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import { standInApi } from '@/test/api'
import CodePage from './page'

vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn() }))
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (address: string) => {
    throw new Error(`goes to ${address}`)
  },
}))

const APP = '/api/v1/me/authenticator'
const CODE = '/api/v1/auth/code'
const KEY = 'MADEKEYS'.repeat(4)
const ADDRESS = `otpauth://totp/polluxkart.com:priya%40example.com?secret=${KEY}&issuer=polluxkart.com`

beforeEach(() => void vi.mocked(openAnew).mockClear())
afterEach(cleanup)

const open = async (next?: string) =>
  render(
    await CodePage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(next === undefined ? {} : { next }),
    }),
  )

function shop(setUp: boolean) {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('get', APP, { setUp })
  api.answers('post', APP, { key: KEY, address: ADDRESS })
  api.answers('post', CODE, undefined)
  return api
}

async function enter(code: string) {
  await userEvent.type(screen.getByRole('textbox', { name: 'Code from your app' }), code)
  await userEvent.click(screen.getByRole('button', { name: 'Go on' }))
}

it('takes the code as the app shows it, and goes on to where the admin wanted to go', async () => {
  const api = shop(true)
  await open('/admin')

  await enter('123 456')

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith('/admin'))
  expect(api.sent).toEqual([{ code: '123456' }])
})

it('never goes on to another website', async () => {
  shop(true)
  await open('https://evil.test')

  await enter('123456')

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith('/'))
})

it('says next to the field that a code is wrong', async () => {
  shop(true).refuses('post', CODE, 'wrong_code', 400)
  await open('/admin')

  await enter('123456')

  const field = screen.getByRole('textbox', { name: 'Code from your app' })
  await vi.waitFor(() => expect(field.getAttribute('aria-invalid')).toBe('true'))
  expect(screen.getByText(/Wait until the app shows the next one/)).toBeTruthy()
  expect(openAnew).not.toHaveBeenCalled()
})

it('shows the key once it is asked for, in three ways', async () => {
  const api = shop(false)
  await open('/admin')
  expect(api.calls).not.toContain(`POST ${APP}`)

  await userEvent.click(screen.getByRole('button', { name: 'I have an app' }))

  expect(
    await screen.findByRole('img', { name: 'Picture for your authenticator app' }),
  ).toBeTruthy()
  const link = screen.getByRole('link', { name: 'Open the app on this phone' })
  expect(link.getAttribute('href')).toBe(ADDRESS)
  expect(screen.getByText('MADE KEYS MADE KEYS MADE KEYS MADE KEYS')).toBeTruthy()

  await enter('123456')
  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith('/admin'))
})

it('sends a shopper on, who needs no code', async () => {
  shop(true).refuses('get', APP, 'forbidden', 403)

  await expect(open('/account')).rejects.toThrow('goes to /account')
})

it('asks for the password first', async () => {
  shop(true).refuses('get', APP, 'unauthenticated', 401)

  await expect(open('/admin').then(() => undefined)).rejects.toThrow(
    'goes to /login?next=%2Flogin%2Fcode%3Fnext%3D%252Fadmin',
  )
})
