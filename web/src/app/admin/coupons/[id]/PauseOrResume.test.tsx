// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { PauseOrResume } from './PauseOrResume'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const STATUS = '/api/v1/admin/promotions/coupons/{id}/status'

it('pauses a running coupon with one press, and says what that means', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<PauseOrResume coupon={{ id: 'c-1', status: 'ACTIVE' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Pause the coupon' }))

  expect((await screen.findByRole('status')).textContent).toBe(
    'Paused. Checkout no longer takes it.',
  )
  expect(api.calls).toContain('PUT /api/v1/admin/promotions/coupons/c-1/status')
  expect(api.sent).toEqual([{ status: 'PAUSED' }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('lets checkout take a paused coupon again', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<PauseOrResume coupon={{ id: 'c-1', status: 'PAUSED' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Let checkout take it again' }))

  await vi.waitFor(() =>
    expect(screen.getByRole('status').textContent).toBe(
      'Running again. Checkout takes it on the days that it has.',
    ),
  )
  expect(api.sent).toEqual([{ status: 'ACTIVE' }])
})

it('says why, when it could not', async () => {
  standInApi().refuses('put', STATUS, 'coupon_not_found', 404)
  render(<PauseOrResume coupon={{ id: 'c-1', status: 'ACTIVE' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Pause the coupon' }))

  expect((await screen.findByRole('alert')).textContent).toBe(
    'We could not find this coupon. Please go back to the list of coupons.',
  )
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})
