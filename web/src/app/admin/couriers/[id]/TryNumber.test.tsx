// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import { TryNumber } from './TryNumber'

afterEach(cleanup)

const TRACKING = '/api/v1/admin/shipping/couriers/{id}/tracking'
const LINK = 'https://courier.example/track/AB%2F12%20C'

async function tryNumber(number: string) {
  await userEvent.type(screen.getByLabelText('Tracking number'), number)
  await userEvent.click(screen.getByRole('button', { name: 'Show the link' }))
}

it('shows what a shopper reads, with the link that opens the courier in a new tab', async () => {
  const api = standInApi()
  api.answers('get', TRACKING, (asked) => ({
    courier: 'Swift Parcels',
    trackingNumber: asked.get('number')!,
    link: LINK,
  }))
  render(<TryNumber courier={{ id: '3' }} />)

  await tryNumber('AB/12 C')

  const result = within(screen.getByRole('status'))
  expect(await result.findByText('Swift Parcels, tracking number AB/12 C')).toBeTruthy()
  const link = result.getByRole('link', { name: LINK })
  expect(link.getAttribute('href')).toBe(LINK)
  expect(link.getAttribute('target')).toBe('_blank')
  expect(link.getAttribute('rel')).toBe('noreferrer')
  expect(api.calls).toContain(
    `GET /api/v1/admin/shipping/couriers/3/tracking?number=${encodeURIComponent('AB/12 C')}`,
  )
})

it('says that there is no link for a courier without a tracking page', async () => {
  standInApi().answers('get', TRACKING, {
    courier: 'Town Post',
    trackingNumber: 'EE123456789IN',
    link: null,
  })
  render(<TryNumber courier={{ id: '3' }} />)

  await tryNumber('EE123456789IN')

  const result = within(screen.getByRole('status'))
  expect(await result.findByText(/^No link: this courier has no tracking page here/)).toBeTruthy()
  expect(result.queryByRole('link')).toBeNull()
})

it('shows a refused number under its field, and no old link', async () => {
  const api = standInApi()
  api.answers('get', TRACKING, { courier: 'Swift Parcels', trackingNumber: '1', link: LINK })
  render(<TryNumber courier={{ id: '3' }} />)
  await tryNumber('1')
  await within(screen.getByRole('status')).findByRole('link')

  api.refuses('get', TRACKING, 'tracking_number_invalid', 400)
  await userEvent.clear(screen.getByLabelText('Tracking number'))
  await tryNumber('   ')

  expect(
    await screen.findByText('A tracking number has one to forty letters, digits or signs.'),
  ).toBeTruthy()
  expect(screen.getByLabelText('Tracking number').getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByRole('status').textContent).toBe('')
})

it('needs a number before it asks', async () => {
  const api = standInApi()
  render(<TryNumber courier={{ id: '3' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Show the link' }))

  expect(await screen.findByText('Please fill this in.')).toBeTruthy()
  expect(api.calls).toEqual([])
})
