// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { STATES, type Address } from '@/lib/address'
import { standInApi } from '@/test/api'
import { AddressForm } from './AddressForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }))

beforeEach(() => void push.mockClear())
afterEach(cleanup)

const HOME: Address = {
  id: '1',
  name: 'Priya Sharma',
  phone: '9876543210',
  line1: 'Flat 4B, Lotus Apartments',
  line2: 'Baner Road',
  landmark: null,
  city: 'Pune',
  state: 'MAHARASHTRA',
  pincode: '411045',
}

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/me/addresses', { id: '7' })
  api.answers('put', '/api/v1/me/addresses/{id}', undefined)
  return api
}

const save = () => userEvent.click(screen.getByRole('button', { name: 'Save the address' }))

it('saves a new address, and goes back to the list', async () => {
  const api = shop()
  render(<AddressForm />)

  await userEvent.type(screen.getByLabelText('Full name'), 'Priya Sharma')
  await userEvent.type(screen.getByLabelText('Mobile number'), '+91 98765 43210')
  await userEvent.type(screen.getByLabelText('Flat, house number, building'), 'Flat 4B')
  await userEvent.type(screen.getByLabelText('Pincode'), '411 045')
  await userEvent.type(screen.getByLabelText('Town or city'), 'Pune')
  await userEvent.selectOptions(screen.getByLabelText('State'), 'Maharashtra')
  await save()

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/account/addresses'))
  // The API tidies what people type.
  expect(api.sent).toEqual([
    {
      name: 'Priya Sharma',
      phone: '+91 98765 43210',
      line1: 'Flat 4B',
      line2: '',
      landmark: '',
      pincode: '411 045',
      city: 'Pune',
      state: 'MAHARASHTRA',
    },
  ])
})

it('changes an address, and begins with what it was', async () => {
  const api = shop()
  render(<AddressForm address={HOME} />)

  await userEvent.clear(screen.getByLabelText('Town or city'))
  await userEvent.type(screen.getByLabelText('Town or city'), 'Nashik')
  await save()

  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.calls).toContain('PUT /api/v1/me/addresses/1')
  expect(api.sent).toEqual([{ ...HOME, id: undefined, landmark: '', city: 'Nashik' }])
})

it('leads back to the checkout with the new address, when the checkout sent the shopper', async () => {
  shop()
  render(<AddressForm forCheckout />)

  await userEvent.type(screen.getByLabelText('Full name'), 'Priya Sharma')
  await userEvent.type(screen.getByLabelText('Mobile number'), '9876543210')
  await userEvent.type(screen.getByLabelText('Flat, house number, building'), 'Flat 4B')
  await userEvent.type(screen.getByLabelText('Pincode'), '411045')
  await userEvent.type(screen.getByLabelText('Town or city'), 'Pune')
  await userEvent.selectOptions(screen.getByLabelText('State'), 'Maharashtra')
  await save()

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/checkout?address=7'))
})

it('leads back to the checkout with the corrected address', async () => {
  shop()
  render(<AddressForm address={HOME} forCheckout />)

  await save()

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/checkout?address=1'))
})

it('asks for what is missing before it sends anything, also for the state', async () => {
  const api = shop()
  render(<AddressForm />)

  await save()

  const missing = screen.getAllByText('Please fill this in.')
  expect(missing).toHaveLength(6)
  expect(screen.getByLabelText('State').getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(screen.getByLabelText('Full name'))
  expect(api.calls).toEqual([])
})

it('says next to the field what the API refuses', async () => {
  shop().refuses('put', '/api/v1/me/addresses/{id}', 'validation_failed', 400, [
    { field: 'pincode', code: 'invalid_format' },
  ])
  render(<AddressForm address={HOME} />)

  await save()

  const pincode = screen.getByLabelText('Pincode')
  await vi.waitFor(() => expect(pincode.getAttribute('aria-invalid')).toBe('true'))
  expect(document.activeElement).toBe(pincode)
  expect(push).not.toHaveBeenCalled()
})

it('offers the states in the order of the alphabet', () => {
  const names = Object.values(STATES)

  expect(names).toHaveLength(36)
  expect(names).toEqual([...names].sort((one, other) => one.localeCompare(other, 'en')))
})
