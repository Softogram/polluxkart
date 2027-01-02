// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import type { TaxSettings } from '@/lib/tax-settings'
import { standInApi } from '@/test/api'
import { COMPLETE, EVERYTHING, NOTHING_YET } from '@/test/tax-settings'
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

it('says what a new shop still needs, and opens every part to type it in', async () => {
  await show(NOTHING_YET)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Tax settings')
  const facts = screen.getByRole('list', { name: 'What is missing' })
  expect(facts.className).toContain('bg-secondary')
  expect(
    within(facts)
      .getAllByRole('listitem')
      .map((fact) => fact.textContent),
  ).toEqual([
    'An invoice still needs the details and the signature.',
    'The pages of the shop do not say who sells yet. They still need the details and customer care and the grievance officer.',
  ])
  const details = screen.getByRole('region', { name: 'On every invoice' })
  expect(details.className).toContain('border-2 border-primary-dark')
  expect(within(details).getByLabelText<HTMLInputElement>('Legal name').value).toBe('')
  // Nothing to go back to, so no "Close".
  expect(within(details).queryByRole('button', { name: 'Close' })).toBeNull()
  const contact = within(screen.getByRole('region', { name: 'Customer care and complaints' }))
  expect(contact.getByLabelText<HTMLInputElement>('Customer care email').value).toBe('')
  const signature = within(screen.getByRole('region', { name: 'The signature' }))
  expect(signature.getByText('There is no signature yet.')).toBeTruthy()
  expect(signature.getByLabelText('Picture of the signature')).toBeTruthy()
  expect(
    within(screen.getByRole('region', { name: 'The top of an invoice' })).getByText(
      'Nothing yet: an invoice needs the details first.',
    ),
  ).toBeTruthy()
  expect(
    within(screen.getByRole('region', { name: 'Below every page of the shop' })).getByText(
      'Nothing yet: the pages still need the details and customer care and the grievance officer.',
    ),
  ).toBeTruthy()
})

it('shows what there is in closed parts, and the top of an invoice beside them', async () => {
  await show(EVERYTHING)

  const facts = within(screen.getByRole('list', { name: 'What is missing' }))
  expect(facts.getByText('Everything that an invoice needs is here.')).toBeTruthy()
  expect(facts.getByText('Every page of the shop shows who sells.')).toBeTruthy()
  const details = screen.getByRole('region', { name: 'On every invoice' })
  expect(details.className).toContain('border border-border')
  expect(within(details).queryByRole('textbox')).toBeNull()
  expect([...details.querySelectorAll('dt, dd')].map((cell) => cell.textContent)).toEqual([
    'Legal name',
    'Sample Traders',
    'GSTIN',
    '09AAAAA0000A1Z0',
    'Registered in',
    'Uttar Pradesh. It decides the tax of every new order.',
    'Address',
    '1 Example Road, Sample Market, Sample Town 226001',
    'Invoice prefix',
    'PK, for the whole financial year',
  ])
  expect(
    within(screen.getByRole('region', { name: 'Customer care and complaints' }))
      .getAllByRole('definition')
      .map((value) => value.textContent),
  ).toEqual(['care@example.com', '9876543210', 'Asha Example, Proprietor'])
  expect(screen.getByRole('img', { name: 'The signature that invoices carry' })).toBeTruthy()
  const top = screen.getByRole('region', { name: 'The top of an invoice' })
  expect(top.parentElement?.className).toContain('lg:w-80')
  expect(top.querySelector('.rounded-lg')?.textContent).toBe(
    'Sample Traders1 Example RoadSample MarketSample Town 226001Uttar PradeshGSTIN 09AAAAA0000A1Z0Invoice numbers begin with PK/',
  )
  expect(
    screen
      .getByRole('region', { name: 'Below every page of the shop' })
      .querySelector('.rounded-lg')?.textContent,
  ).toBe('Customer carecare@example.com9876543210Grievance officerAsha Example, Proprietor')
})

it('opens a part with "Change", with the focus on its first field, and closes it again', async () => {
  await show(EVERYTHING)

  const contact = screen.getByRole('region', { name: 'Customer care and complaints' })
  await userEvent.click(
    within(contact).getByRole('button', { name: 'Change customer care and complaints' }),
  )
  expect(contact.className).toContain('border-2 border-primary-dark')
  expect(document.activeElement).toBe(within(contact).getByLabelText('Customer care email'))
  expect(within(contact).getByRole('button', { name: 'Save customer care' }).className).toContain(
    'bg-primary',
  )
  await userEvent.click(within(contact).getByRole('button', { name: 'Close' }))
  expect(within(contact).queryByLabelText('Customer care email')).toBeNull()
  expect(document.activeElement).toBe(
    within(contact).getByRole('button', { name: 'Change customer care and complaints' }),
  )
})

// #171: the pages need no signature.
it('says that every page shows who sells, also while an invoice still needs the signature', async () => {
  await show({ ...EVERYTHING, signature: NOTHING_YET.signature, complete: false })

  expect(screen.getByText('An invoice still needs the signature.')).toBeTruthy()
  expect(screen.getByText('Every page of the shop shows who sells.')).toBeTruthy()
  const sections = within(screen.getByRole('main'))
    .getAllByRole('region')
    .map((region) => region.getAttribute('aria-label'))
  expect(sections).toEqual([
    'On every invoice',
    'Customer care and complaints',
    'The signature',
    'The top of an invoice',
    'Below every page of the shop',
  ])
  expect(
    within(screen.getByRole('region', { name: 'The signature' })).getByLabelText(
      'Picture of the signature',
    ),
  ).toBeTruthy()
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
