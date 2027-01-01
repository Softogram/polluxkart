// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { Courier } from '@/lib/couriers'
import { standInApi } from '@/test/api'
import CourierPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/couriers/3',
  useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }),
}))

afterEach(cleanup)

const ID = '00000000-0000-4000-8000-000000000003'
const COURIER = '/api/v1/admin/shipping/couriers/{id}'
const SWIFT: Courier = {
  id: ID,
  name: 'Swift Parcels',
  status: 'OFFERED',
  trackingPage: 'https://courier.example/track/{number}',
  version: 2,
}

async function show(courier: Courier) {
  const api = standInApi()
  api.answers('get', COURIER, courier)
  render(
    await CourierPage({ params: Promise.resolve({ id: ID }) } as PageProps<'/admin/couriers/[id]'>),
  )
  return api
}

it('asks its two questions at the left, with "Try it" and hiding it at the right', async () => {
  await show(SWIFT)

  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'CouriersSwift Parcels',
  )
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Swift Parcels')
  expect(screen.getByText('Offered').closest('span')?.className).toContain('rounded-md')
  const form = screen.getByRole('form', { name: 'Change the courier' })
  expect(
    within(form)
      .getAllByRole('region')
      .map((box) => box.getAttribute('aria-label')),
  ).toEqual(['What is it called?', 'Where do shoppers follow a parcel?'])
  expect(
    within(form)
      .getAllByRole('region')
      .map((box) => box.querySelector('[aria-hidden]')?.textContent),
  ).toEqual(['1', '2'])
  expect(
    within(form)
      .getAllByRole('listitem')
      .map((step) => step.textContent),
  ).toEqual([
    "Open the courier's page for one parcel.",
    'Copy its address into the field below.',
    'Write {number} where the tracking number stands.',
  ])
  expect(within(form).getByLabelText<HTMLInputElement>('Tracking page (optional)').value).toBe(
    'https://courier.example/track/{number}',
  )
  const tryIt = screen.getByRole('region', { name: 'Try it' })
  expect(tryIt.className).toContain('bg-secondary')
  expect(tryIt.parentElement?.className).toContain('lg:w-90')
  expect(
    within(tryIt).getByLabelText('Tracking number').closest('.rounded-lg')?.className,
  ).toContain('bg-background')
  const stops = within(screen.getByRole('region', { name: 'When the shop stops using it' }))
  expect(stops.getByText(/A courier is never deleted\./)).toBeTruthy()
  expect(stops.getByRole('button', { name: 'Hide the courier' })).toBeTruthy()
  expect(
    screen.getByRole('link', { name: 'Everything done to this courier' }).getAttribute('href'),
  ).toBe(`/admin/audit?subject=${ID}`)
})

it('says that a hidden courier is hidden, and offers it again', async () => {
  await show({ ...SWIFT, status: 'HIDDEN', trackingPage: null })

  const hidden = within(screen.getByRole('region', { name: 'This courier is hidden' }))
  expect(hidden.getByText(/It is not offered for new parcels\./)).toBeTruthy()
  expect(hidden.getByRole('button', { name: 'Offer the courier again' })).toBeTruthy()
  expect(screen.getAllByText('Hidden').length).toBeGreaterThan(0)
  expect(screen.getByLabelText<HTMLInputElement>('Tracking page (optional)').value).toBe('')
})

it('says what went wrong when the courier does not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', COURIER, 'service_unavailable', 503)

  render(
    await CourierPage({ params: Promise.resolve({ id: ID }) } as PageProps<'/admin/couriers/[id]'>),
  )

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.queryByRole('form')).toBeNull()
})
