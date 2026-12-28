// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { savedFiles } from '@/test/saved-files'
import Gstr1Page from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/invoices/gstr-1',
  useRouter: () => ({}),
}))

const INVOICES = '/api/v1/admin/invoices'
const EXPORT = '/api/v1/admin/invoices/gstr-1'
const ZIP = ['application/zip', 'PK made up'] as const

const { saved } = savedFiles()

beforeEach(() => {
  // Still 31 December in London, and the first hour of the new year in India.
  vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-31T18:45:00Z') })
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

const show = async () => render(await Gstr1Page())

/** The page as an admin sees it. */
async function showAdmin() {
  const api = standInApi()
  api.answers('get', INVOICES, { items: [], page: 1, size: 1, totalItems: 0, totalPages: 0 })
  await show()
  return api
}

const list = () => screen.getByLabelText<HTMLSelectElement>('Month or quarter')
const button = () => screen.getByRole('button', { name: 'Download the numbers' })

// W4
it('has chosen the last month that is over in India, and says which ones are not', async () => {
  await showAdmin()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Numbers for your accountant')
  expect(list().selectedOptions[0]!.text).toBe('December 2026')
  const [months, quarters] = within(list()).getAllByRole('group')
  expect(months!.getAttribute('label')).toBe('One month')
  expect(quarters!.getAttribute('label')).toBe('A quarter, three months')
  const first = (group: HTMLElement) =>
    within(group)
      .getAllByRole('option')
      .slice(0, 2)
      .map(({ textContent }) => textContent)
  expect(first(months!)).toEqual(['January 2027 (not over yet)', 'December 2026'])
  expect(first(quarters!)).toEqual([
    'January to March 2027 (not over yet)',
    'October to December 2026',
  ])
  expect(screen.getByRole('link', { name: 'Back to the invoices' }).getAttribute('href')).toBe(
    '/admin/invoices',
  )
})

// W5
it('saves the numbers of the month, and then of a quarter, under their own names', async () => {
  const api = await showAdmin()
  api.handsOut('post', EXPORT, ...ZIP)

  await userEvent.click(button())
  expect((await screen.findByText('The file is downloading.')).getAttribute('role')).toBe('status')
  await userEvent.selectOptions(list(), 'October to December 2026')
  await userEvent.click(button())
  await vi.waitFor(() => expect(saved).toHaveLength(2))

  expect(api.sent).toEqual([
    { month: '2026-12', span: 'MONTH' },
    { month: '2026-10', span: 'QUARTER' },
  ])
  expect(saved.map(({ name }) => name)).toEqual([
    'gstr-1-2026-12.zip',
    'gstr-1-2026-10-to-2026-12.zip',
  ])
  expect(saved[0]!.file.type).toBe('application/zip')
  expect(await saved[0]!.file.text()).toBe('PK made up')
})

// W6
it('says in words why there is no file, keeps the choice, and can be pressed again', async () => {
  const api = await showAdmin()
  api.refuses('post', EXPORT, 'internal_error', 500)
  await userEvent.selectOptions(list(), 'November 2026')

  await userEvent.click(button())

  expect((await screen.findByRole('alert')).textContent).toBe(
    'Something went wrong on our side. Please try again in a moment.',
  )
  expect(saved).toEqual([])
  expect(list().selectedOptions[0]!.text).toBe('November 2026')
  expect(document.activeElement).toBe(button())

  api.handsOut('post', EXPORT, ...ZIP)
  await userEvent.click(button())
  await screen.findByText('The file is downloading.')
  expect(screen.queryByRole('alert')).toBeNull()
  expect(saved.map(({ name }) => name)).toEqual(['gstr-1-2026-11.zip'])
})

// W6
it.each([
  ['unauthenticated', 401, ';/login?next=%2Fadmin%2Finvoices%2Fgstr-1;'],
  ['totp_required', 403, ';/login/code?next=%2Fadmin%2Finvoices%2Fgstr-1;'],
  ['forbidden', 403, 'NEXT_HTTP_ERROR_FALLBACK;404'],
] as const)('leads whoever gets %s to where they belong', async (code, status, elsewhere) => {
  standInApi().refuses('get', INVOICES, code, status)

  await expect(show()).rejects.toMatchObject({
    digest: expect.stringContaining(elsewhere) as string,
  })
})
