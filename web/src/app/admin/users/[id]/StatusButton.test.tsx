// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { StatusButton } from './StatusButton'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const STATUS = '/api/v1/admin/users/{id}/status'
const PRIYA = { id: 'priya', email: 'priya.sharma@example.com' }
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

it('asks first, naming the account, and then disables it', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<StatusButton account={{ ...PRIYA, status: 'ACTIVE' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Disable this account' }))
  const question = within(screen.getByRole('alertdialog', { name: 'Disable this account?' }))
  expect(
    question.getByText(/priya\.sharma@example\.com is signed out everywhere at once/),
  ).toBeTruthy()
  expect(puts(api.calls)).toEqual([])
  await userEvent.click(question.getByRole('button', { name: 'Disable the account' }))

  expect(await screen.findByText('Disabled. They are signed out everywhere.')).toBeTruthy()
  expect(puts(api.calls)).toEqual(['PUT /api/v1/admin/users/priya/status'])
  expect(api.sent).toEqual([{ status: 'DISABLED' }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('changes nothing when the admin goes back', async () => {
  const api = standInApi()
  render(<StatusButton account={{ ...PRIYA, status: 'ACTIVE' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Disable this account' }))
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Go back' }),
  )

  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(puts(api.calls)).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})

it('enables a disabled account without a question, because that takes nothing away', async () => {
  const api = standInApi()
  api.answers('put', STATUS, undefined)
  render(<StatusButton account={{ ...PRIYA, status: 'DISABLED' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Enable this account' }))

  expect(await screen.findByText('Enabled. They can sign in again.')).toBeTruthy()
  expect(api.sent).toEqual([{ status: 'ACTIVE' }])
  expect(refresh).toHaveBeenCalledOnce()
})

it.each([
  ['account_is_admin', 409, /account cannot be changed here/],
  ['account_not_found', 404, /does not exist any more/],
] as const)('says why the shop refused (%s)', async (code, status, sentence) => {
  const api = standInApi()
  api.refuses('put', STATUS, code, status)
  render(<StatusButton account={{ ...PRIYA, status: 'ACTIVE' }} />)

  await userEvent.click(screen.getByRole('button', { name: 'Disable this account' }))
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Disable the account' }),
  )

  expect(await screen.findByText(sentence)).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})
