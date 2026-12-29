// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { COMPLETE, NOTHING_YET } from '@/test/tax-settings'
import { DetailsForm } from './DetailsForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const SETTINGS = '/api/v1/admin/invoices/settings'

const LABELS = {
  legalName: 'Legal name',
  gstin: 'GSTIN',
  state: 'State where the shop is registered',
  addressLine1: 'Registered address, first line',
  addressLine2: 'Second line (optional)',
  city: 'Town or city',
  pincode: 'Pincode',
  invoicePrefix: 'Invoice prefix',
}
type Name = keyof typeof LABELS

const field = (name: Name) => screen.getByLabelText<HTMLInputElement>(LABELS[name])
const isWrong = (name: Name) => field(name).getAttribute('aria-invalid') === 'true'
const wrongOnes = () => (Object.keys(LABELS) as Name[]).filter(isWrong)
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save the details' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

async function fill(name: Name, text: string) {
  await userEvent.clear(field(name))
  if (text) await userEvent.type(field(name), text)
}

it('shows what the shop keeps', () => {
  render(<DetailsForm settings={COMPLETE} />)

  for (const name of Object.keys(LABELS) as Name[]) expect(field(name).value).toBe(COMPLETE[name])
})

it('is empty in a new shop, but for the state', () => {
  render(<DetailsForm settings={NOTHING_YET} />)

  for (const name of Object.keys(LABELS) as Name[])
    expect(field(name).value).toBe(name === 'state' ? 'UTTAR_PRADESH' : '')
})

it('saves everything that was typed, with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', SETTINGS, undefined)
  render(<DetailsForm settings={NOTHING_YET} />)

  await fill('legalName', 'Sample Traders')
  await fill('gstin', '29aaaaa0000a1zy')
  await userEvent.selectOptions(field('state'), 'Karnataka')
  await fill('addressLine1', '1 Example Road')
  await fill('city', 'Sample Town')
  await fill('pincode', '560 001')
  await fill('invoicePrefix', 'pk')
  await save()

  expect((await screen.findByText('Saved.')).getAttribute('role')).toBe('status')
  expect(puts(api.calls)).toEqual([`PUT ${SETTINGS}?version=0`])
  expect(api.sent).toEqual([
    {
      legalName: 'Sample Traders',
      gstin: '29aaaaa0000a1zy',
      state: 'KARNATAKA',
      addressLine1: '1 Example Road',
      addressLine2: '',
      city: 'Sample Town',
      pincode: '560 001',
      invoicePrefix: 'pk',
    },
  ])
  expect(refresh).toHaveBeenCalledOnce()
})

it('asks for every field but the second line of the address, and begins at the first', async () => {
  const api = standInApi()
  render(<DetailsForm settings={NOTHING_YET} />)

  await save()

  expect(wrongOnes()).toEqual([
    'legalName',
    'gstin',
    'addressLine1',
    'city',
    'pincode',
    'invoicePrefix',
  ])
  expect(document.activeElement).toBe(field('legalName'))
  expect(puts(api.calls)).toEqual([])
})

it.each<[Name, string]>([
  ['gstin', '09AAAAA0000A1Z'],
  ['gstin', '09AAAAA0000A1Z00'],
  ['gstin', '09AAAAA-0000A1Z0'],
  ['pincode', '22600'],
  ['pincode', '026001'],
  ['invoicePrefix', 'PKRT'],
  ['invoicePrefix', 'P-K'],
])('refuses %s "%s" before it sends anything', async (name, text) => {
  const api = standInApi()
  render(<DetailsForm settings={COMPLETE} />)

  await fill(name, text)
  await save()

  expect(wrongOnes()).toEqual([name])
  expect(document.activeElement).toBe(field(name))
  expect(puts(api.calls)).toEqual([])
})

it.each([
  ['gstin_mistyped', 'gstin', /compare it with the GST certificate/],
  ['gstin_of_another_state', 'gstin', /do not belong to the state/],
  ['state_charges_utgst', 'state', /charges UTGST/],
  ['invoice_prefix_in_use', 'invoicePrefix', /all of them begin with the same prefix/],
  [
    'invoice_prefix_reserved',
    'invoicePrefix',
    /credit notes begin with CN and those of delivery challans with DC/,
  ],
] as const)('says at the right field what %s means', async (code, name, words) => {
  const api = standInApi()
  api.refuses('put', SETTINGS, code, 400)
  render(<DetailsForm settings={COMPLETE} />)

  await save()

  await vi.waitFor(() => expect(wrongOnes()).toEqual([name]))
  expect(screen.getByText(words)).toBeTruthy()
  expect(document.activeElement).toBe(field(name))
  expect(screen.queryByRole('alert')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('puts each mistake that the shop found at its field', async () => {
  const api = standInApi()
  api.refuses('put', SETTINGS, 'validation_failed', 400, [
    { field: 'city', code: 'invalid_length' },
    { field: 'addressLine2', code: 'invalid_length' },
  ])
  render(<DetailsForm settings={COMPLETE} />)

  await save()

  await vi.waitFor(() => expect(wrongOnes()).toEqual(['addressLine2', 'city']))
})

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', SETTINGS, 'concurrent_update', 409)
  render(<DetailsForm settings={COMPLETE} />)

  await fill('city', 'Other Town')
  await save()

  expect(await screen.findByText(/Somebody changed this at the same time/)).toBeTruthy()
  expect(field('city').value).toBe('Other Town')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('takes what the API takes, and lets nobody type more', () => {
  const { components } = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: {
        TaxSettingsForm: {
          required: string[]
          properties: Record<Name, { maxLength?: number; pattern?: string }>
        }
      }
    }
  }
  const { required, properties } = components.schemas.TaxSettingsForm
  render(<DetailsForm settings={COMPLETE} />)

  for (const name of Object.keys(LABELS) as Name[]) {
    expect(field(name).required, name).toBe(required.includes(name))
    const { maxLength, pattern } = properties[name]
    if (maxLength) expect(field(name).maxLength, name).toBe(maxLength)
    // The form is less strict, because the API puts small letters and spaces right.
    expect(Boolean(field(name).pattern), name).toBe(Boolean(pattern))
    if (pattern) expect(COMPLETE[name], name).toMatch(new RegExp(`^(?:${pattern})$`))
  }
})
