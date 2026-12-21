// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import type { Check } from '@/lib/delivery-areas'
import { standInApi } from '@/test/api'
import { CheckPincode } from './CheckPincode'

afterEach(cleanup)

const CHECK = '/api/v1/admin/inventory/delivery-areas/check'

const IN_CIRCLE: Check = {
  pincode: '999001',
  district: 'Northfield',
  state: 'UTTAR_PRADESH',
  latitude: 26.82,
  longitude: 80.92,
  area: 'a',
  areaName: 'Lucknow city',
  because: 'CIRCLE',
  metres: 6200,
  radiusMetres: 15000,
  outcome: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 4,
  cashOnDelivery: true,
  alsoCoveredBy: ['Courier list', 'Uttar Pradesh'],
}

const sentences = () =>
  [...screen.getByRole('status').querySelectorAll('p')].map((line) => line.textContent)

async function check(pincode: string) {
  const field = screen.getByLabelText('Pincode')
  await userEvent.clear(field)
  if (pincode) await userEvent.type(field, pincode)
  await userEvent.click(screen.getByRole('button', { name: 'Check' }))
}

it('says which area answers, why, what shoppers read, and who else covers the pincode', async () => {
  const api = standInApi()
  api.answers('get', CHECK, IN_CIRCLE)
  render(<CheckPincode />)

  await check('999001')

  await vi.waitFor(() =>
    expect(sentences()).toEqual([
      '999001 is in Northfield, Uttar Pradesh. Its point is 26.82, 80.92.',
      'Lucknow city answers, because the pincode is 6.2 km from the middle of its circle of 15 km.',
      'Shoppers read: Delivery to Northfield, Uttar Pradesh in 2 to 4 days. Cash on Delivery is available.',
      'Lower in the list, Courier list, Uttar Pradesh cover it too.',
    ]),
  )
  expect(api.calls).toEqual([`GET ${CHECK}?pincode=999001`])
  expect(screen.getByRole('link', { name: 'Lucknow city' }).getAttribute('href')).toBe(
    '/admin/delivery-areas/a',
  )
})

it('says when Everywhere else answers, and when the pincode has no point', async () => {
  const api = standInApi()
  api.answers('get', CHECK, {
    ...IN_CIRCLE,
    latitude: null,
    longitude: null,
    area: 'rest',
    areaName: 'Everywhere else',
    because: 'EVERYWHERE_ELSE',
    metres: null,
    radiusMetres: null,
    outcome: 'NOT_DELIVERED',
    fewestDays: null,
    mostDays: null,
    cashOnDelivery: false,
    alsoCoveredBy: [],
  })
  render(<CheckPincode />)

  await check('999042')

  await vi.waitFor(() =>
    expect(sentences()).toEqual([
      '999001 is in Northfield, Uttar Pradesh. It has no point, so no circle covers it.',
      'Everywhere else answers, because no area covers it.',
      'Shoppers read: We do not deliver to Northfield, Uttar Pradesh yet. Try another address.',
    ]),
  )
})

it('says that the shop does not know a pincode that is not in the directory', async () => {
  const api = standInApi()
  api.answers('get', CHECK, {
    pincode: '999999',
    outcome: 'UNKNOWN_PINCODE',
    cashOnDelivery: false,
    alsoCoveredBy: [],
  })
  render(<CheckPincode />)

  await check('999999')

  await vi.waitFor(() =>
    expect(sentences()).toEqual([
      'The shop does not know the pincode 999999. No area answers for it until an import brings it.',
    ]),
  )
})

it('asks nothing for what is no pincode, and says why at the field', async () => {
  const api = standInApi()
  render(<CheckPincode />)

  await check('09999')

  expect(screen.getByText('A pincode has six digits and does not begin with 0.')).toBeTruthy()
  expect(screen.getByLabelText('Pincode').getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(screen.getByLabelText('Pincode'))
  expect(api.calls).toEqual([])
  expect(sentences()).toEqual([])
})

it('says what went wrong when the answer does not come, and leaves no older answer beside it', async () => {
  const api = standInApi()
  api.answers('get', CHECK, IN_CIRCLE)
  render(<CheckPincode />)
  await check('999001')
  await vi.waitFor(() => expect(sentences()).toHaveLength(4))
  api.refuses('get', CHECK, 'service_unavailable', 503)

  await check('999001')

  await vi.waitFor(() => expect(screen.getByRole('alert')).toBeTruthy())
  expect(screen.getByRole('alert').textContent).not.toMatch(/503|service_unavailable/)
  expect(sentences()).toEqual([])
})
