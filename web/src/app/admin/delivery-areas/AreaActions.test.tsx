// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import '@/test/dialog'
import type { Detail } from '@/lib/delivery-areas'
import { standInApi } from '@/test/api'
import { DeleteArea, RestForm } from './AreaActions'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }))

beforeEach(() => void push.mockClear())
afterEach(cleanup)

const AREAS = '/api/v1/admin/inventory/delivery-areas'
const AREA = '/api/v1/admin/inventory/delivery-areas/{id}'
const PREVIEW = '/api/v1/admin/inventory/delivery-areas/{id}/preview'

const REST: Detail = {
  id: 'rest',
  name: 'Everywhere else',
  everywhereElse: true,
  rule: 'NOT_DECIDED',
  fewestDays: null,
  mostDays: null,
  cashOnDelivery: false,
  version: 4,
  parts: { states: [], districts: [], pincodes: [], circles: [] },
  answersFor: 19000,
  answered: [],
  unknownPincodes: [],
}
const CITY: Detail = {
  ...REST,
  id: 'a',
  name: 'Lucknow city',
  everywhereElse: false,
  version: 2,
  parts: { ...REST.parts, pincodes: ['999001'] },
}

const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('saves what Everywhere else promises at once, because it moves no pincode', async () => {
  const api = standInApi()
  api.answers('put', AREA, undefined)
  render(<RestForm area={REST} />)
  expect(screen.queryByLabelText('Name')).toBeNull()
  expect(screen.queryByRole('button', { name: 'Show what changes' })).toBeNull()

  await userEvent.click(screen.getByRole('radio', { name: 'Yes, in a number of days' }))
  await userEvent.type(screen.getByLabelText('Fewest days'), '5')
  await userEvent.type(screen.getByLabelText('Most days'), '7')
  await userEvent.click(screen.getByRole('checkbox', { name: 'Offer Cash on Delivery here' }))
  await press('Save')

  await vi.waitFor(() => expect(push).toHaveBeenCalledWith('/admin/delivery-areas'))
  expect(api.calls.filter((call) => !call.includes('csrf'))).toEqual([
    `PUT ${AREAS}/rest?version=4`,
  ])
  expect(api.sent).toEqual([
    {
      name: 'Everywhere else',
      parts: { states: [], districts: [], pincodes: [], circles: [] },
      rule: 'IN_DAYS',
      fewestDays: 5,
      mostDays: 7,
      cashOnDelivery: true,
    },
  ])
})

it('says why Everywhere else was not saved', async () => {
  const api = standInApi()
  api.refuses('put', AREA, 'concurrent_update', 409)
  render(<RestForm area={{ ...REST, rule: 'NOT_DELIVERED' }} />)

  await press('Save')

  await vi.waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/at the same time/))
  expect(push).not.toHaveBeenCalled()
  // Days that are wrong stand at their fields, and nothing is sent.
  await userEvent.click(screen.getByRole('radio', { name: 'Yes, in a number of days' }))
  await press('Save')
  expect(screen.getAllByText('From 1 to 30.')).toHaveLength(2)
  expect(api.calls.filter((call) => call.startsWith('PUT'))).toHaveLength(1)
})

it('names where the pincodes of an area go before it deletes the area', async () => {
  const api = standInApi()
  api.answers('post', PREVIEW, {
    moves: [
      {
        from: 'Lucknow city',
        to: 'Everywhere else',
        pincodes: 3,
        first: ['999001', '999002', '999003'],
      },
    ],
    answersFor: 0,
    unknownPincodes: [],
    withoutPointCount: 0,
    withoutPoint: [],
  })
  api.answers('delete', AREA, undefined)
  render(<DeleteArea area={CITY} />)

  await press('Delete the area')

  const dialog = await screen.findByRole('alertdialog')
  expect(dialog.querySelector('h2')!.textContent).toBe('Delete Lucknow city?')
  expect(dialog.textContent).toContain(
    '3 pincodes move from Lucknow city to Everywhere else: 999001, 999002 and 999003.',
  )
  expect(api.sent).toEqual([{}])

  await userEvent.click(
    [...dialog.querySelectorAll('button')].find(
      (button) => button.textContent === 'Delete the area',
    )!,
  )

  await vi.waitFor(() => expect(push).toHaveBeenCalledWith('/admin/delivery-areas'))
  expect(api.calls.filter((call) => !call.includes('csrf'))).toEqual([
    `POST ${AREAS}/a/preview?version=2`,
    `DELETE ${AREAS}/a?version=2`,
  ])
})

it('deletes nothing when the admin goes back, and says why a delete was refused', async () => {
  const api = standInApi()
  api.answers('post', PREVIEW, {
    moves: [],
    answersFor: 0,
    unknownPincodes: [],
    withoutPointCount: 0,
    withoutPoint: [],
  })
  api.refuses('delete', AREA, 'concurrent_update', 409)
  render(<DeleteArea area={CITY} />)

  await press('Delete the area')
  const dialog = await screen.findByRole('alertdialog')
  expect(dialog.textContent).toContain('No pincode moves.')
  await userEvent.click(screen.getByRole('button', { name: 'Go back' }))
  expect(api.calls.some((call) => call.startsWith('DELETE'))).toBe(false)

  await press('Delete the area')
  await userEvent.click(
    [...(await screen.findByRole('alertdialog')).querySelectorAll('button')].find(
      (button) => button.textContent === 'Delete the area',
    )!,
  )

  await vi.waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/at the same time/))
  expect(push).not.toHaveBeenCalled()
})
