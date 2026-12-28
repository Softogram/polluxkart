// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { CONTACT, NOTHING_YET } from '@/test/tax-settings'
import { ContactForm } from './ContactForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const CONTACT_ADDRESS = '/api/v1/admin/invoices/settings/contact'

const LABELS = {
  supportEmail: 'Customer care email',
  supportPhone: 'Customer care mobile number',
  grievanceOfficerName: 'Grievance officer',
  grievanceOfficerDesignation: 'Their designation',
}
type Name = keyof typeof LABELS
const NAMES = Object.keys(LABELS) as Name[]

const field = (name: Name) => screen.getByLabelText<HTMLInputElement>(LABELS[name])
const isWrong = (name: Name) => field(name).getAttribute('aria-invalid') === 'true'
const wrongOnes = () => NAMES.filter(isWrong)
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save customer care' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

async function fill(name: Name, text: string) {
  await userEvent.clear(field(name))
  if (text) await userEvent.type(field(name), text)
}

it('shows what the shop keeps', () => {
  render(<ContactForm contact={CONTACT} />)

  for (const name of NAMES) expect(field(name).value).toBe(CONTACT[name])
})

it('is empty in a new shop', () => {
  render(<ContactForm contact={NOTHING_YET.contact} />)

  for (const name of NAMES) expect(field(name).value).toBe('')
})

it('saves everything that was typed, with the version of the contact that it showed', async () => {
  const api = standInApi()
  api.answers('put', CONTACT_ADDRESS, undefined)
  // The details have a version of their own, which the form never sends.
  render(<ContactForm contact={{ ...NOTHING_YET.contact, version: 7 }} />)

  await fill('supportEmail', 'care@example.com')
  await fill('supportPhone', '+91 98765 43210')
  await fill('grievanceOfficerName', 'Asha Example')
  await fill('grievanceOfficerDesignation', 'Proprietor')
  await save()

  expect((await screen.findByText('Saved.')).getAttribute('role')).toBe('status')
  expect(puts(api.calls)).toEqual([`PUT ${CONTACT_ADDRESS}?version=7`])
  expect(api.sent).toEqual([
    {
      supportEmail: 'care@example.com',
      supportPhone: '+91 98765 43210',
      grievanceOfficerName: 'Asha Example',
      grievanceOfficerDesignation: 'Proprietor',
    },
  ])
  expect(refresh).toHaveBeenCalledOnce()
})

it('asks for every field, and begins at the first', async () => {
  const api = standInApi()
  render(<ContactForm contact={NOTHING_YET.contact} />)

  await save()

  expect(wrongOnes()).toEqual(NAMES)
  expect(document.activeElement).toBe(field('supportEmail'))
  expect(puts(api.calls)).toEqual([])
})

it('refuses what is no email address before it sends anything', async () => {
  const api = standInApi()
  render(<ContactForm contact={CONTACT} />)

  await fill('supportEmail', 'care at example')
  await save()

  expect(wrongOnes()).toEqual(['supportEmail'])
  expect(puts(api.calls)).toEqual([])
})

// The API puts +91, a 0, spaces and hyphens right, and says when a number is no mobile one.
it('puts each mistake that the shop found at its field', async () => {
  const api = standInApi()
  api.refuses('put', CONTACT_ADDRESS, 'validation_failed', 400, [
    { field: 'supportPhone', code: 'invalid_format' },
  ])
  render(<ContactForm contact={CONTACT} />)

  await fill('supportPhone', '0522 2345678')
  await save()

  await vi.waitFor(() => expect(wrongOnes()).toEqual(['supportPhone']))
  expect(document.activeElement).toBe(field('supportPhone'))
  expect(field('supportPhone').value).toBe('0522 2345678')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', CONTACT_ADDRESS, 'concurrent_update', 409)
  render(<ContactForm contact={CONTACT} />)

  await fill('grievanceOfficerDesignation', 'Partner')
  await save()

  expect(await screen.findByText(/Somebody changed this at the same time/)).toBeTruthy()
  expect(field('grievanceOfficerDesignation').value).toBe('Partner')
  expect(refresh).not.toHaveBeenCalled()
})

it('takes what the API takes, and lets nobody type more', () => {
  const { components } = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: {
        TaxSettingsContactForm: {
          required: string[]
          properties: Record<Name, { maxLength?: number }>
        }
      }
    }
  }
  const { required, properties } = components.schemas.TaxSettingsContactForm
  render(<ContactForm contact={CONTACT} />)

  expect(required.toSorted()).toEqual(NAMES.toSorted())
  for (const name of NAMES) {
    expect(field(name).required, name).toBe(true)
    const { maxLength } = properties[name]
    if (maxLength) expect(field(name).maxLength, name).toBe(maxLength)
  }
  expect(field('supportEmail').type).toBe('email')
  expect(field('supportPhone').type).toBe('tel')
})
