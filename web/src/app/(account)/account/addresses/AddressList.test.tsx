// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Address } from '@/lib/address'
import { standInApi } from '@/test/api'
import { AddressList } from './AddressList'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

// The test environment has no showModal.
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}

beforeEach(() => void refresh.mockClear())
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
const OFFICE: Address = { ...HOME, id: '2', line1: '12 MG Road', city: 'Bengaluru' }

function shop() {
  const api = standInApi()
  api.answers('delete', '/api/v1/me/addresses/{id}', undefined)
  api.answers('post', '/api/v1/me/addresses/{id}/default', undefined)
  return api
}

const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('shows each address as it stands on a parcel, and which one is the default', () => {
  render(<AddressList addresses={[HOME, OFFICE]} />)

  const [home, office] = screen.getAllByRole('listitem')
  const lines = within(home!)
    .getAllByText(/./, { selector: 'p' })
    .map(({ textContent }) => textContent.trim())
  expect(lines).toEqual([
    'Priya Sharma Default',
    'Flat 4B, Lotus Apartments',
    'Baner Road',
    'Pune 411045',
    'Maharashtra',
    'Phone: 98765 43210',
  ])
  expect(office!.textContent).not.toContain('Default')
  expect(within(home!).queryByRole('button', { name: /^Make default/ })).toBeNull()
  expect(within(home!).getByRole('link').getAttribute('href')).toBe('/account/addresses/1')
})

it('leads to the first one', () => {
  render(<AddressList addresses={[]} />)

  expect(screen.getByText('No address yet')).toBeTruthy()
  const link = screen.getByRole('link', { name: 'Add an address' })
  expect(link.getAttribute('href')).toBe('/account/addresses/new')
})

it('makes another one the default, and says so', async () => {
  const api = shop()
  render(<AddressList addresses={[HOME, OFFICE]} />)

  await press('Make default Priya Sharma, 12 MG Road')

  expect(
    (await screen.findByText('Priya Sharma, 12 MG Road is the default now.')).getAttribute('role'),
  ).toBe('status')
  expect(api.calls).toContain('POST /api/v1/me/addresses/2/default')
  expect(refresh).toHaveBeenCalledOnce()
})

it('asks before it deletes one', async () => {
  const api = shop()
  render(<AddressList addresses={[HOME, OFFICE]} />)

  await press('Delete Priya Sharma, 12 MG Road')
  const dialog = screen.getByRole('alertdialog', { name: 'Delete this address?' })
  expect(dialog.textContent).toContain('Priya Sharma, 12 MG Road, Baner Road, Bengaluru')
  await press('Go back')
  expect(api.calls).toEqual([])

  await press('Delete Priya Sharma, 12 MG Road')
  await press('Delete the address')

  expect(await screen.findByText('The address is deleted.')).toBeTruthy()
  expect(api.calls.filter((call) => call.startsWith('DELETE'))).toEqual([
    'DELETE /api/v1/me/addresses/2',
  ])
  expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))
})

it('says what went wrong, and asks for the list again', async () => {
  shop().refuses('post', '/api/v1/me/addresses/{id}/default', 'address_not_found', 404)
  render(<AddressList addresses={[HOME, OFFICE]} />)

  await press('Make default Priya Sharma, 12 MG Road')

  expect((await screen.findByRole('alert')).textContent).toBe(
    'This address does not exist any more.',
  )
  expect(refresh).toHaveBeenCalledOnce()
})
