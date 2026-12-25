// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import { reportInBrowser } from '@/lib/api/report-in-browser'
import ErrorPage from './error'

vi.mock('@/lib/api/report-in-browser', () => ({ reportInBrowser: vi.fn() }))
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh: vi.fn() }) }))

afterEach(cleanup)

it('says the general sentence, with the number that the log of the server has too', () => {
  const broke = Object.assign(new Error('hidden by Next.js'), { digest: '1234567' })
  render(<ErrorPage error={broke} retry={() => {}} />)

  expect(screen.getByRole('alert').textContent).toContain('Something went wrong on our side.')
  expect(screen.getByText('1234567')).toBeTruthy()
})

it('says the general sentence for an error of the API too, with its request id', () => {
  const refused = new ApiError({ code: 'coupon_refused', status: 409, requestId: 'request-1' })
  render(<ErrorPage error={refused} retry={() => {}} />)

  expect(screen.getByRole('alert').textContent).toContain('Something went wrong on our side.')
  expect(screen.getByRole('alert').textContent).not.toContain('coupon')
  expect(screen.getByText('request-1')).toBeTruthy()
})

/** React catches it for this page, so the browser itself does not hear of it. */
it('reports what broke, once for each error', () => {
  const broke = new Error('hidden')
  const { rerender } = render(<ErrorPage error={broke} retry={() => {}} />)
  rerender(<ErrorPage error={broke} retry={() => {}} />)

  expect(vi.mocked(reportInBrowser).mock.calls.filter(([error]) => error === broke)).toHaveLength(1)
})
