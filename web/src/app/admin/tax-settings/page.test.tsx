// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { TaxSettings } from '@/lib/tax-settings'
import { standInApi } from '@/test/api'
import { COMPLETE, NOTHING_YET } from '@/test/tax-settings'
import TaxSettingsPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/tax-settings',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const SETTINGS = '/api/v1/admin/invoices/settings'

async function show(settings: TaxSettings) {
  const api = standInApi()
  api.answers('get', SETTINGS, settings)
  render(await TaxSettingsPage())
  return api
}

it('says what a new shop still needs, and offers to type it in', async () => {
  await show(NOTHING_YET)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Tax settings')
  expect(screen.getByText('An invoice still needs the details and the signature.')).toBeTruthy()
  const details = within(screen.getByRole('region', { name: 'The details' }))
  expect(details.getByLabelText<HTMLInputElement>('Legal name').value).toBe('')
  const signature = within(screen.getByRole('region', { name: 'The signature' }))
  expect(signature.getByText('There is no signature yet.')).toBeTruthy()
})

it('says that nothing is missing, and shows what there is', async () => {
  await show(COMPLETE)

  expect(screen.getByText('Everything that an invoice needs is here.')).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('GSTIN').value).toBe('09AAAAA0000A1Z0')
  expect(screen.getByRole('img', { name: 'The signature that invoices carry' })).toBeTruthy()
})

it('asks the API once', async () => {
  const api = await show(COMPLETE)

  expect(api.calls).toEqual([`GET ${SETTINGS}`])
})

it('says what went wrong, with the reference, when the settings do not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', SETTINGS, 'service_unavailable', 503)

  render(await TaxSettingsPage())

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByLabelText('GSTIN')).toBeNull()
})
