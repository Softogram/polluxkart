// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { OfferOrHide } from './OfferOrHide'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const STATUS = '/api/v1/admin/shipping/couriers/{id}/status'

it('hides an offered courier with one press, and says what that means', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<OfferOrHide courier={{ id: '3', status: 'OFFERED' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Hide the courier' }))

  expect((await screen.findByRole('status')).textContent).toBe(
    'Hidden. It is no longer offered for new parcels.',
  )
  expect(api.calls).toContain('PUT /api/v1/admin/shipping/couriers/3/status')
  expect(api.sent).toEqual([{ status: 'HIDDEN' }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('offers a hidden courier again', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<OfferOrHide courier={{ id: '3', status: 'HIDDEN' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Offer the courier again' }))

  await vi.waitFor(() =>
    expect(screen.getByRole('status').textContent).toBe('Offered again for new parcels.'),
  )
  expect(api.sent).toEqual([{ status: 'OFFERED' }])
})

it('takes back what it said when the next press fails', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<OfferOrHide courier={{ id: '3', status: 'OFFERED' }} />)
  await userEvent.click(screen.getByRole('button', { name: 'Hide the courier' }))
  await vi.waitFor(() => expect(screen.getByRole('status').textContent).not.toBe(''))

  api.refuses('put', STATUS, 'courier_not_found', 404)
  await userEvent.click(screen.getByRole('button', { name: 'Hide the courier' }))

  expect(await screen.findByRole('alert')).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('')
})

it('says why, when it could not', async () => {
  standInApi().refuses('put', STATUS, 'courier_not_found', 404)
  render(<OfferOrHide courier={{ id: '3', status: 'OFFERED' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Hide the courier' }))

  expect((await screen.findByRole('alert')).textContent).toBe(
    'We could not find this courier. Please go back to the list of couriers.',
  )
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})
