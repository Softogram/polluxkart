// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ApiError, type ErrorCode } from '@/lib/api/errors'
import { SHOP_NAME } from '@/lib/shop'
import { PageFailed } from './PageFailed'

vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (address: string) => {
    throw new Error(`goes to ${address}`)
  },
  notFound: () => {
    throw new Error('is not found')
  },
}))

beforeEach(() => void vi.spyOn(console, 'error').mockImplementation(() => {}))
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

const show = (code: ErrorCode, status: number) => {
  const error = new ApiError({ code, status, requestId: 'request-1' })
  render(<PageFailed error={error} page="/account" />)
  return error
}

it('shows what happened, with the reference', () => {
  show('service_unavailable', 503)

  expect(screen.getByRole('alert').textContent).toContain(`${SHOP_NAME} is not available`)
  expect(screen.getByText('request-1')).toBeTruthy()
  expect(screen.getByRole('main').querySelector('h1')?.textContent).toBe('That did not work')
})

it.each(['unauthenticated', 'account_deleted'] as const)(
  'sends a visitor who is not signed in (%s) to the sign-in page, and back',
  (code) => {
    expect(() => show(code, 401)).toThrow('goes to /login?next=%2Faccount')
  },
)

it('sends an admin who has not entered the code to the page for it, and back', () => {
  expect(() => show('totp_required', 403)).toThrow('goes to /login/code?next=%2Faccount')
})

it.each([
  ['not_found', 404],
  ['category_not_found', 404],
  ['forbidden', 403],
  ['validation_failed', 400],
] as const)('says "not found" for what does not exist, or not for them (%s)', (code, status) => {
  expect(() => show(code, status)).toThrow('is not found')
})

// Next.js throws to steer how a page is built. A page that catches everything must give that back.
it('passes on what is not an error of the API', () => {
  const signal = new Error('from Next.js')

  expect(() => render(<PageFailed error={signal} page="/account" />)).toThrow(signal)
})

it('leaves a trace in the log when it is our fault, and only then', () => {
  const error = show('internal_error', 500)
  expect(console.error).toHaveBeenCalledExactlyOnceWith(error)

  show('rate_limited', 429)
  expect(console.error).toHaveBeenCalledOnce()
})
